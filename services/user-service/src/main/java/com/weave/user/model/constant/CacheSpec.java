package com.weave.user.model.constant;

import java.time.Duration;

public final class CacheSpec {

    private CacheSpec() {}

    /**
     * 用户交互缓存
     */
    public static final class ActionCache {
        public static final String USER_ACTION_CACHE_LOCK = "user:action:cache";
        public static final String USER_LIKED_POSTS = "user:liked:posts";
        public static final String USER_COLLECTED_POSTS = "user:collected:posts";
        public static final String USER_VIEWED_POSTS = "user:viewed:posts";
        public static final Duration USER_ACTION_CACHE_TTL = Duration.ofMinutes(130);
        public static final Duration USER_INFO_CACHE_TTL = Duration.ofMinutes(130);
    }

    public static final class InfoCache {
        public static final String USER_INFO_CACHE = "user:info";
        public static final Duration USER_INFO_CACHE_TTL = Duration.ofMinutes(130);
    }

    public static final class RelationCache {
        public static final String RELATION_INFO_CACHE = "relation:info";
        public static final Duration RELATION_INFO_CACHE_TTL = Duration.ofMinutes(130);

        /**
         * 关系记录分页缓存（ZSet：目标用户ID -> 关系记录ID）
         * <p>与上面的 SET 缓存是两类结构，必须使用不同的键，否则会 WRONGTYPE
         */
        public static final String USER_FOLLOW_RECORDS = "user:follow:records";
        public static final String USER_MUTE_RECORDS = "user:mute:records";
        public static final String USER_BLOCK_RECORDS = "user:block:records";
        public static final Duration RELATION_RECORDS_CACHE_TTL = Duration.ofMinutes(130);
    }
}
