package com.weave.rabbitmq.message;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Duration;
import java.util.Map;

/**
 * 缓存消息体
 */
public class CacheMessage {

    /**
     * 单个缓存
     * <p>key，value，过期时间
     */
    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class CacheOne {
        private String key;
        private Object value;
        private Duration duration;
    }

    /**
     * 批量缓存
     * <p>缓存Map，过期时间
     */
    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class CacheBatch<T> {
        private Map<String, T> cacheMap;
        private Duration duration;
    }
}
