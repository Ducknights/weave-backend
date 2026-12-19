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
 * **有效期由服务端固定**（{@link FileUrlCacheService#URL_EXPIRY_SECONDS}，1 小时），
 * 客户端只能传 Key，不能指定时长。缓存与 URL 稳定性由 {@link FileUrlCacheService} 负责。
 * <p>
 *     Key 中的 UUID 段充当能力令牌
 * —— 拿到 Key 才能换 URL，而 Key 只会出现在对应内容的接口响应里。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class FileUrlService {

    private final FileUrlCacheService cacheService;

    /**
     * 单个 Key 签名
     */
    public String getUrl(String key) {
        return cacheService.sign(normalize(key));
    }

    /**
     * 批量签名。空 Key 会被过滤；单个 Key 失败不影响其余 Key（值为 null）
     */
    public Map<String, String> getUrls(List<String> keys) {
        Map<String, String> result = new LinkedHashMap<>();
        if (keys == null || keys.isEmpty()) {
            return result;
        }
        for (String raw : keys) {
            if (raw == null || raw.isBlank()) {
                continue;
            }
            String key = raw.trim();
            if (result.containsKey(key)) {
                continue;
            }
            try {
                result.put(key, cacheService.sign(normalize(key)));
            } catch (Exception e) {
                log.warn("获取文件 URL 失败: key={}", key, e);
                result.put(key, null);
            }
        }
        return result;
    }

    /**
     * Key 只允许相对路径：不允许绝对路径、协议前缀或 {@code ..}，避免被当作跳转/越权入口
     */
    private String normalize(String key) {
        if (key == null || key.isBlank()) {
            throw new IllegalArgumentException("对象 Key 不能为空");
        }
        String trimmed = key.trim();
        // 避免被当作跳转/越权入口
        if (trimmed.startsWith("/") || trimmed.contains("..") || trimmed.contains("://")) {
            throw new IllegalArgumentException("非法的对象 Key: " + key);
        }
        return trimmed;
    }
}
