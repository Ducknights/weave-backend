package com.weave.redis.bloom;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.redisson.api.RBloomFilter;
import org.redisson.api.RedissonClient;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.Collection;
import java.util.List;
import java.util.Objects;

/**
 * 布隆过滤器的唯一对外入口。
 * <p>
 * 设计约定：
 * <ul>
 *   <li><b>只回答"可能不存在"</b>：{@code false} 才是结论，{@code true} 只是"可能存在"。
 *       不要用它判断"能否访问"，可见性交给业务层。</li>
 *   <li><b>一律 fail-open</b>：未启用、ID 形状不合法、Redis 异常、预热未就绪，
 *       全部返回 {@code true}。布隆的假阴性意味着真实资源被判 404，
 *       必须是"宁可漏放，不可错杀"。</li>
 *   <li><b>写入只在事务提交之后生效</b>：回滚不该留下痕迹。</li>
 * </ul>
 */
@Slf4j
@RequiredArgsConstructor
public class BloomService {

    private static final String READY_SUFFIX = ":ready";

    private final RedissonClient redissonClient;
    private final BloomFilters filters;
    private final BloomProperties properties;

    /** 过滤器是否真正可用（开关打开且至少初始化成功一个） */
    public boolean isEnabled() {
        return properties.isEnabled() && !filters.isEmpty();
    }

    /**
     * 该资源是否"可能存在"。
     *
     * @return {@code false} 表示一定不存在；{@code true} 表示可能存在或无法判断
     */
    public boolean mightExist(BloomResource resource, Object rawId) {
        if (!isEnabled()) {
            return true;
        }
        // 获取过滤器
        RBloomFilter<String> filter = filters.of(resource);
        // 获取标准 ID
        String id = resource.canonicalize(rawId);
        // 过滤器不存在或 ID 不合法时按可能存在处理
        if (filter == null || id == null) {
            return true;
        }
        // 查询过滤器
        try {
            return filter.contains(id);
        } catch (RuntimeException e) {
            // 查询失败按可能存在处理
            log.warn("[Bloom] 查询失败，按可能存在处理: resource={}, id={}", resource, id, e);
            return true;
        }
    }

    /**
     * 资源创建成功后登记。若当前处于事务中，则推迟到提交之后再加，
     * 这样回滚不会在过滤器里留下"存在"的记录。
     */
    public void markCreated(BloomResource resource, Object rawId) {
        if (!isEnabled()) {
            return;
        }
        String id = resource.canonicalize(rawId);
        if (id == null) {
            return;
        }
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    doAdd(resource, id);
                }
            });
        } else {
            doAdd(resource, id);
        }
    }

    /**
     * 批量登记（预热、对账场景直接调用，不参与事务）。
     *
     * @return 本次真正新写入的元素个数；未启用或无有效 ID 时返回 0
     */
    public int markCreatedAll(BloomResource resource, Collection<?> rawIds) {
        if (!isEnabled() || rawIds == null || rawIds.isEmpty()) {
            return 0;
        }
        RBloomFilter<String> filter = filters.of(resource);
        if (filter == null) {
            return 0;
        }
        List<String> ids = rawIds.stream()
                .map(resource::canonicalize)
                .filter(Objects::nonNull)
                .distinct()
                .toList();
        if (ids.isEmpty()) {
            return 0;
        }
        try {
            // Redisson 3.39 的批量接口：整页一次 Lua，而不是每个 ID 一次往返
            long added = filter.add(ids);
            log.debug("[Bloom] 批量登记 {}/{} 条: resource={}", added, ids.size(), resource);
            return (int) added;
        } catch (RuntimeException e) {
            log.error("[Bloom] 批量登记异常: resource={}, size={}", resource, ids.size(), e);
            return 0;
        }
    }

    /**
     * 预热是否已完成。未完成时调用方不应拦截 —— 否则空过滤器会把所有真实 ID 判成不存在。
     */
    public boolean isReady(BloomResource resource) {
        if (!isEnabled()) {
            return false;
        }
        try {
            return redissonClient.getBucket(readyKey(resource)).isExists();
        } catch (RuntimeException e) {
            log.warn("[Bloom] 读取就绪标记失败: resource={}", resource, e);
            return false;
        }
    }

    /** 预热结束后打标，此后过滤器才可以参与拦截 */
    public void markReady(BloomResource resource, boolean ready) {
        try {
            if (ready) {
                redissonClient.getBucket(readyKey(resource)).set(true);
            } else {
                redissonClient.getBucket(readyKey(resource)).delete();
            }
        } catch (RuntimeException e) {
            log.warn("[Bloom] 写入就绪标记失败: resource={}, ready={}", resource, ready, e);
        }
    }

    /**
     * 清空并重建过滤器。注意 {@code RBloomFilter} 不支持自动扩容，
     * 元素数逼近 {@link BloomResource#capacity()} 时只能靠重建扩容。
     */
    public void reset(BloomResource resource) {
        RBloomFilter<String> filter = filters.of(resource);
        if (filter == null) {
            return;
        }
        markReady(resource, false);
        filter.delete();
        boolean initialized = filter.tryInit(resource.capacity(), resource.falseProbability());
        log.info("[Bloom] 重建过滤器: resource={}, key={}, initialized={}",
                resource, resource.redisKey(), initialized);
    }

    /** 已写入的估算元素数 */
    public long count(BloomResource resource) {
        RBloomFilter<String> filter = filters.of(resource);
        if (filter == null) {
            return -1L;
        }
        try {
            return filter.count();
        } catch (RuntimeException e) {
            log.warn("[Bloom] 读取元素数失败: resource={}", resource, e);
            return -1L;
        }
    }

    /** 容量使用率，超过 0.8 就该考虑扩容重建 */
    public double loadFactor(BloomResource resource) {
        long count = count(resource);
        return count < 0 ? 0 : (double) count / resource.capacity();
    }

    private void doAdd(BloomResource resource, String id) {
        RBloomFilter<String> filter = filters.of(resource);
        if (filter == null) {
            return;
        }
        try {
            if (filter.add(id)) {
                // 增量登记的唯一观测点：打开 com.weave.redis.bloom=debug 就能看到每次新建
                log.debug("[Bloom] 增量登记: resource={}, id={}, key={}", resource, id, resource.redisKey());
            } else {
                log.error("[Bloom] 登记失败，容量可能已满: resource={}, id={}, count={}, capacity={}",
                        resource, id, count(resource), resource.capacity());
            }
        } catch (RuntimeException e) {
            log.error("[Bloom] 登记异常: resource={}, id={}", resource, id, e);
        }
    }

    private static String readyKey(BloomResource resource) {
        return resource.redisKey() + READY_SUFFIX;
    }
}
