package com.weave.redis.bloom;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/**
 * 布隆过滤器开关、预热与对账参数。
 * <p>
 * 只在 {@code enabled=true} 时才创建 Redis 里的过滤器；为 false 时
 * {@link BloomService} 依然注入成功，但所有判断都按"可能存在"放行，
 * 业务代码不需要写 if 判空。
 */
@Data
@ConfigurationProperties(prefix = "weave.bloom")
public class BloomProperties {

    /** 总开关，默认关闭 */
    private boolean enabled = false;

    /** 启动预热：每页扫描的元素个数 */
    private int warmupBatchSize = 2_000;

    /** 启动预热：是否在应用就绪时自动把存量 ID 灌进布隆过滤器 */
    private boolean warmupOnStartup = true;

    /** 定时对账：把"事务已提交但 Redis 写失败"漏掉的 ID 补登记回来 */
    private Reconcile reconcile = new Reconcile();

    @Data
    public static class Reconcile {

        /** 是否启用定时对账 */
        private boolean enabled = true;

        /**
         * 对账间隔（毫秒），即 {@code BloomSyncJob#reconcile} 上
         * {@code @Scheduled(fixedDelayString = "${weave.bloom.reconcile.interval-ms:600000}")} 的值。
         * <p>
         * 刻意用毫秒而不是 {@code Duration}：Spring 的 {@code fixedDelayString} 只接受纯毫秒数
         * 或 ISO-8601（{@code PT10M}），写 {@code 10m} 会在启动时直接抛 NumberFormatException；
         * 同时也沿用了项目里 {@code recommend.hot.refresh-interval-ms} 的命名习惯。
         */
        private long intervalMs = 600_000L;

        /** 回看窗口：每次扫描"最近这段时间内新建"的 ID */
        private Duration lookback = Duration.ofHours(2);

        /** 容量告警阈值：使用率超过它就说明该重建扩容了 */
        private double capacityAlertThreshold = 0.8;
    }
}
