package com.weave.redis.config;

import com.weave.redis.bloom.BloomFilters;
import com.weave.redis.bloom.BloomProperties;
import com.weave.redis.bloom.BloomResource;
import com.weave.redis.bloom.BloomService;
import lombok.extern.slf4j.Slf4j;
import org.redisson.api.RBloomFilter;
import org.redisson.api.RedissonClient;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.EnumMap;

/**
 * 布隆过滤器装配。
 * <p>
 * 只在 {@code weave.bloom.enabled=true} 时才真的去 Redis 里创建过滤器；
 * {@link BloomService} 无论如何都会注册，未启用时退化为"全部放行"，
 * 这样业务侧的调用点不需要任何 if。
 */
@Slf4j
@Configuration
@ConditionalOnClass(RedissonClient.class)
@EnableConfigurationProperties(BloomProperties.class)
public class BloomConfig {

    @Bean
    @ConditionalOnProperty(prefix = "weave.bloom", name = "enabled", havingValue = "true")
    public BloomFilters bloomFilters(RedissonClient redissonClient) {
        EnumMap<BloomResource, RBloomFilter<String>> filters = new EnumMap<>(BloomResource.class);
        for (BloomResource resource : BloomResource.values()) {
            try {
                RBloomFilter<String> filter = redissonClient.getBloomFilter(resource.redisKey());
                // 已存在时 tryInit 返回 false，沿用 Redis 中的容量与误判率，不会重置数据
                boolean initialized = filter.tryInit(resource.capacity(), resource.falseProbability());
                if (!initialized) {
                    log.info("[Bloom] {} 已存在，沿用既有容量与误判率", resource.redisKey());
                }
                // 把真实位宽打出来：运维看这一行就知道内存占用（bits / 8 字节）
                log.info("[Bloom] {} 就绪: expected={}, fpp={}, bits={}, k={}",
                        resource.redisKey(),
                        filter.getExpectedInsertions(),
                        filter.getFalseProbability(),
                        filter.getSize(),
                        filter.getHashIterations());
                filters.put(resource, filter);
            } catch (RuntimeException e) {
                // 单个资源初始化失败不应拖垮应用：该资源退化为不拦截
                log.error("[Bloom] 初始化失败，该资源不做拦截: resource={}", resource, e);
            }
        }
        return new BloomFilters(filters);
    }

    @Bean
    @ConditionalOnMissingBean
    public BloomService bloomService(RedissonClient redissonClient,
                                     ObjectProvider<BloomFilters> bloomFilters,
                                     BloomProperties properties) {
        return new BloomService(redissonClient,
                bloomFilters.getIfAvailable(BloomFilters::empty),
                properties);
    }
}
