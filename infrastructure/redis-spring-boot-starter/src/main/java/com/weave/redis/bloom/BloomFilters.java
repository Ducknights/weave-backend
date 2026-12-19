package com.weave.redis.bloom;

import org.redisson.api.RBloomFilter;

import java.util.Collection;
import java.util.EnumMap;
import java.util.Map;

/**
 * 全部布隆过滤器的持有者。
 * <p>
 * 用专用类型而不是裸 {@code Map} 当 Bean，是为了避开 Spring 对
 * {@code Map<K, V>} 注入点"按 Bean 名聚合"的语义歧义；同时把
 * "过滤器可以不存在（未启用 / 初始化失败）"这件事显式表达出来。
 */
public final class BloomFilters {

    private static final BloomFilters EMPTY = new BloomFilters(Map.of());

    private final Map<BloomResource, RBloomFilter<String>> byResource;

    public BloomFilters(Map<BloomResource, RBloomFilter<String>> byResource) {
        EnumMap<BloomResource, RBloomFilter<String>> copy = new EnumMap<>(BloomResource.class);
        copy.putAll(byResource);
        this.byResource = Map.copyOf(copy);
    }

    /** 未启用时的空集合：所有查询按"可能存在"处理（fail-open） */
    public static BloomFilters empty() {
        return EMPTY;
    }

    /** 取某个资源的过滤器，未启用时返回 {@code null} */
    public RBloomFilter<String> of(BloomResource resource) {
        return byResource.get(resource);
    }

    public boolean isEmpty() {
        return byResource.isEmpty();
    }

    public Collection<BloomResource> resources() {
        return byResource.keySet();
    }
}
