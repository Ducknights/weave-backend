package com.weave.file.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 读路径签名：对象 Key → 浏览器可直接访问的临时 GET URL。
 * <p>
 * 有效期在这里统一夹紧，避免前端申请超长（或负数）URL；缓存与稳定性由
 * {@link FileUrlCacheService} 负责。
 * <p>
 * 注意这里**不做归属校验**：读路径本身就是"看别人的图片"（别人的头像、别人帖子里的图），
 * 按 Key 里的 userId 校验 owner 会直接把正常浏览挡掉。Key 中的 UUID 段充当能力令牌
 * —— 拿到 Key 才能换 URL，而 Key 只会出现在对应内容的接口响应里。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class FileUrlService {

    /** 默认有效期：1 小时 */
    public static final int DEFAULT_EXPIRY = 3600;
    /** 最小有效期：1 分钟（防止前端传 0 或负数） */
    public static final int MIN_EXPIRY = 60;
    /** 最大有效期：24 小时（防止前端申请长期链接） */
    public static final int MAX_EXPIRY = 86400;

    private final FileUrlCacheService cacheService;

    /**
     * 单个 Key 签名。
     *
     * @param key    对象 Key，例如 {@code res/12/202412/9f3c.jpg}
     * @param expiry 有效期（秒），null 用默认值
     */
    public String getUrl(String key, Integer expiry) {
        String normalized = normalize(key);
        int effective = clamp(expiry);
        return cacheService.sign(normalized, effective);
    }

    /**
     * 批量签名。空 Key 会被过滤；单个 Key 失败不影响其余 Key（值为 null）。
     * <p>
     * 用顺序流而不是 parallelStream：结果是写进同一个 Map 的，并行写非线程安全集合
     * 会出现丢条甚至死循环；签名本身是本地计算，并行没有收益。
     */
    public Map<String, String> getUrls(List<String> keys, Integer expiry) {
        Map<String, String> result = new LinkedHashMap<>();
        if (keys == null || keys.isEmpty()) {
            return result;
        }
        int effective = clamp(expiry);
        for (String raw : keys) {
            if (raw == null || raw.isBlank()) {
                continue;
            }
            String key = raw.trim();
            if (result.containsKey(key)) {
                continue;
            }
            try {
                result.put(key, cacheService.sign(normalize(key), effective));
            } catch (Exception e) {
                log.warn("获取文件 URL 失败: key={}", key, e);
                result.put(key, null);
            }
        }
        return result;
    }

    private int clamp(Integer expiry) {
        if (expiry == null || expiry <= 0) {
            return DEFAULT_EXPIRY;
        }
        return Math.min(Math.max(expiry, MIN_EXPIRY), MAX_EXPIRY);
    }

    /**
     * Key 只允许相对路径：不允许绝对路径、协议前缀或 {@code ..}，避免被当作跳转/越权入口。
     */
    private String normalize(String key) {
        if (key == null || key.isBlank()) {
            throw new IllegalArgumentException("对象 Key 不能为空");
        }
        String trimmed = key.trim();
        if (trimmed.startsWith("/") || trimmed.contains("..") || trimmed.contains("://")) {
            throw new IllegalArgumentException("非法的对象 Key: " + key);
        }
        return trimmed;
    }
}