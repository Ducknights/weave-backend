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
 */
@Service
@RequiredArgsConstructor
public class FileUrlCacheService {

    private final MinioUtil minioUtil;

    /**
     * 签名并缓存。缓存 key 带上 expiry —— 同一个 Key 申请不同有效期必须分开缓存，
     * 否则先申请 7 天、再申请 1 小时会拿到同一个（更长的）URL。
     * <p>
     * TTL 固定 300s 且不做随机抖动：缓存条目一定比 URL 本身先过期，
     * 保证"缓存里取出来的 URL 一定还在有效期内"。
     */
    @RedisCacheable(value = CacheKey.FILE_URL, key = "#key + ':' + #expiry", expire = 300, isRandom = false)
    public String sign(String key, int expiry) {
        return minioUtil.getPresignedUrl(key, expiry);
    }
}