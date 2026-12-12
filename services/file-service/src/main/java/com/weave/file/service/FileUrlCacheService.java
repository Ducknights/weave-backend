package com.weave.file.service;

import com.weave.minio.util.MinioUtil;
import com.weave.redis.annotation.RedisCacheable;
import com.weave.redis.constant.CacheKey;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/**
 * 单个对象 Key 的读 URL 缓存层。
 * <p>
 * 单独抽成一个 Bean，是为了让 {@link FileUrlService} 的批量方法能走到 Spring 代理
 * —— 同一个 Bean 内部调用不会触发 {@code @RedisCacheable} 的 AOP。
 * <p>
 * 缓存必须放在这里的原因不是"签名慢"（签名是本地 HMAC，微秒级），而是**URL 稳定性**：
 * MinIO 预签名会带上当前时间戳，同一个 Key 每次签名结果都不同；不缓存的话前端每刷一次
 * 页面就拿到一批新 URL，浏览器缓存全部失效、图片重复下载。
 * <p>
 * 有效期是**服务端常量**，不接受客户端传入：预签名 URL 是短期能力凭证，
 * 由调用方决定时长等于把"能外传多久"的控制权交出去；而且它一旦进入缓存 key，
 * 客户端就能为同一个对象造出任意多条缓存条目（缓存污染）。
 */
@Service
@RequiredArgsConstructor
public class FileUrlCacheService {

    /**
     * 读 URL 有效期（秒）。服务端固定 1 小时，客户端无法指定。
     * <p>
     * 若将来要按用途区分（例如上传后预览用短链），应传语义枚举由服务端映射成秒数，
     * 仍然不要把"秒数"暴露成客户端可传的参数。
     */
    public static final int URL_EXPIRY_SECONDS = 3600;

    /**
     * 缓存 TTL（秒）。必须小于 {@link #URL_EXPIRY_SECONDS}，
     * 否则会出现"缓存里取出来的 URL 已经过期"。
     */
    private static final int CACHE_TTL_SECONDS = 300;

    private final MinioUtil minioUtil;

    /**
     * 签名并缓存。缓存 key 只有对象 Key —— 有效期固定，不需要也不应该进 key。
     */
    @RedisCacheable(value = CacheKey.FILE_URL, key = "#key", expire = CACHE_TTL_SECONDS, isRandom = false)
    public String sign(String key) {
        return minioUtil.getPresignedUrl(key, URL_EXPIRY_SECONDS);
    }
}