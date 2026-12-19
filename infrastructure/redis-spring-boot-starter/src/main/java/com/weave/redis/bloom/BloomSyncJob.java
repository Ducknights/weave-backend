package com.weave.redis.bloom;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.ApplicationListener;
import org.springframework.scheduling.annotation.Scheduled;

import java.time.Instant;
import java.util.List;
import java.util.Locale;

/**
 * 布隆过滤器的存量预热 + 定时对账。
 * <p>
 * 两条路径分工明确：
 * <ol>
 *   <li><b>预热（一次性）</b>：应用就绪后在守护线程里按 ID 升序分页扫全表，把存量 ID 灌进过滤器；
 *       扫完写 {@code bloom:<resource>:ready}。在此之前 {@link BloomService#isReady} 为 false，
 *       网关一律放行 —— 避免"过滤器还是空的就开始拦截"导致全站 404。</li>
 *   <li><b>对账（定时）</b>：{@link #reconcile()} 由 Spring 的 TaskScheduler 按
 *       {@code weave.bloom.reconcile.interval} 驱动，扫"最近 {@code lookback} 内新建"的 ID，
 *       把<b>事务已提交但 Redis 写失败</b>而漏登记的补回来。这是本设计唯一会丢数据的地方，
 *       必须有对账兜底；顺带检查容量使用率（{@code RBloomFilter} 不会自动扩容，满了误判率会飙升）。</li>
 * </ol>
 * 对账依赖各服务启动类上的 {@code @EnableScheduling}。
 */
@Slf4j
@RequiredArgsConstructor
public abstract class BloomSyncJob implements ApplicationListener<ApplicationReadyEvent> {

    protected final BloomService bloomService;
    protected final BloomProperties properties;

    /** 本任务负责的资源类型 */
    protected abstract BloomResource resource();

    /**
     * 预热：按 ID 升序取一页全量数据。
     *
     * @param cursor 上一页最后一个 ID（首页为 {@code null}）
     * @return 空列表表示扫描结束
     */
    protected abstract List<Object> fetchPage(Object cursor, int limit);

    /**
     * 对账：取 {@code since} 之后新建、且 ID 严格大于 {@code cursor} 的一页数据。
     *
     * @param cursor 上一页最后一个 ID（首页为 {@code null}）
     * @return 空列表表示本轮扫描结束
     */
    protected abstract List<Object> fetchSince(Instant since, Object cursor, int limit);

    /** 预热是一次性的，跑完就结束，所以单独起一个守护线程，不占用调度线程池 */
    @Override
    public void onApplicationEvent(ApplicationReadyEvent event) {
        if (!properties.isEnabled() || !properties.isWarmupOnStartup()) {
            return;
        }
        Thread worker = new Thread(this::warmup,
                "bloom-warmup-" + resource().name().toLowerCase(Locale.ROOT));
        worker.setDaemon(true);
        worker.start();
    }

    /**
     * 定时对账。{@code fixedDelay} 语义：上一轮跑完才开始计时，不会自我叠加；
     * 调度线程池只有 1 个线程时，分批扫描要尽快返回，避免长期占住调度器。
     * <p>
     * 注意 {@code fixedDelayString} 只认纯毫秒数或 ISO-8601（{@code PT10M}），
     * 写 {@code 10m} 会在启动时抛 NumberFormatException —— 这里沿用项目里
     * {@code recommend.hot.refresh-interval-ms} 的 {@code -ms} 约定。
     */
    @Scheduled(fixedDelayString = "${weave.bloom.reconcile.interval-ms:600000}")
    public void reconcile() {
        if (!properties.isEnabled() || !properties.getReconcile().isEnabled()) {
            return;
        }
        if (!bloomService.isReady(resource())) {
            log.debug("[Bloom] 预热未完成，跳过对账: resource={}", resource());
            return;
        }
        Instant since = Instant.now().minus(properties.getReconcile().getLookback());
        int batch = properties.getWarmupBatchSize();
        Object cursor = null;
        int scanned = 0;
        int added = 0;
        while (true) {
            List<Object> page = fetchSince(since, cursor, batch);
            if (page == null || page.isEmpty()) {
                break;
            }
            added += bloomService.markCreatedAll(resource(), page);
            scanned += page.size();
            cursor = page.get(page.size() - 1);
            if (page.size() < batch) {
                break;
            }
        }
        if (added > 0) {
            // 补登记命中说明这些 ID 在创建时的实时写入丢了，值得告警
            log.warn("[Bloom] 对账补登记 {} 条（实时写入有遗漏）: resource={}, lookback={}, scanned={}",
                    added, resource(), properties.getReconcile().getLookback(), scanned);
        } else {
            log.debug("[Bloom] 对账完成: resource={}, lookback={}, scanned={}, 无遗漏",
                    resource(), properties.getReconcile().getLookback(), scanned);
        }
        checkCapacity();
    }

    private void warmup() {
        if (bloomService.isReady(resource())) {
            log.info("[Bloom] {} 已预热，跳过", resource());
            return;
        }
        long startedAt = System.currentTimeMillis();
        int total = 0;
        Object cursor = null;
        try {
            while (true) {
                List<Object> page = fetchPage(cursor, properties.getWarmupBatchSize());
                if (page == null || page.isEmpty()) {
                    break;
                }
                bloomService.markCreatedAll(resource(), page);
                total += page.size();
                cursor = page.get(page.size() - 1);
            }
            bloomService.markReady(resource(), true);
            log.info("[Bloom] 预热完成: resource={}, total={}, cost={}ms",
                    resource(), total, System.currentTimeMillis() - startedAt);
        } catch (RuntimeException e) {
            log.error("[Bloom] 预热失败，过滤器保持未就绪（放行不拦截）: resource={}, scanned={}",
                    resource(), total, e);
        }
    }

    private void checkCapacity() {
        double load = bloomService.loadFactor(resource());
        if (load > properties.getReconcile().getCapacityAlertThreshold()) {
            log.warn("[Bloom] 容量接近上限，误判率会上升，需要 reset 后重新预热: "
                            + "resource={}, load={}%, capacity={}",
                    resource(), Math.round(load * 100), resource().capacity());
        }
    }
}
