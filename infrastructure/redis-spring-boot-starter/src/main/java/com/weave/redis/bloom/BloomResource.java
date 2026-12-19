package com.weave.redis.bloom;

import com.weave.redis.constant.CacheKey;

import java.util.Locale;
import java.util.regex.Pattern;

/**
 * 布隆过滤器守护的资源类型。
 * <p>
 * 一个资源的全部元数据（Redis key、容量、误判率、ID 形状）只在这里定义一次，
 * 上层不再出现 {@code Long}/{@code String} 的类型分叉，也不需要维护
 * "哪些路径段不是 ID" 的排除名单 —— 形状不合法就是"不是 ID"，直接放行。
 */
public enum BloomResource {

    /** 用户 ID：雪花号，19 位以内纯数字 */
    USER(CacheKey.BLOOM_USER_FILTER, 1_000_000L, 0.001, "\\d{1,19}"),

    /** 帖子 ID：雪花号，19 位以内纯数字 */
    POST(CacheKey.BLOOM_POST_FILTER, 1_000_000L, 0.001, "\\d{1,19}"),

    /** 评论 ID：MongoDB ObjectId，24 位小写 hex */
    COMMENT(CacheKey.BLOOM_COMMENT_FILTER, 5_000_000L, 0.001, "[0-9a-f]{24}");

    private final String redisKey;
    private final long capacity;
    private final double falseProbability;
    private final Pattern shape;

    BloomResource(String redisKey, long capacity, double falseProbability, String shape) {
        this.redisKey = redisKey;
        this.capacity = capacity;
        this.falseProbability = falseProbability;
        this.shape = Pattern.compile(shape);
    }

    /**
     * 把任意来源的 ID 规范化成"布隆元素"。
     * <p>
     * 必须规范化的原因有两个：
     * <ol>
     *   <li>Redisson 的 {@code RBloomFilter<T>} 是对 <b>codec 序列化后的字节</b> 做哈希的，
     *       写入方用 {@code Long}、查询方用 {@code String} 会落到完全不同的位上 ——
     *       真实的 ID 会被判成"不存在"。统一成字符串是唯一的解。</li>
     *   <li>形状校验顺带过滤掉路径里的静态段（{@code /api/post/hot} 的 {@code hot}），
     *       于是"排除名单"这种极易腐化的配置可以整段删掉。</li>
     * </ol>
     *
     * @return 合法 ID 的规范形；{@code null} 表示这不是一个 ID，调用方应放行
     */
    public String canonicalize(Object raw) {
        if (raw == null) {
            return null;
        }
        String text = raw instanceof Number number
                ? Long.toString(number.longValue())
                : raw.toString().trim();
        text = text.toLowerCase(Locale.ROOT);
        return shape.matcher(text).matches() ? text : null;
    }

    /** Redis 中承载该布隆过滤器的 key */
    public String redisKey() {
        return redisKey;
    }

    /** 布隆过滤器：预期元素数量 */
    public long capacity() {
        return capacity;
    }

    /** 布隆过滤器：误判率（false positive probability） */
    public double falseProbability() {
        return falseProbability;
    }
}
