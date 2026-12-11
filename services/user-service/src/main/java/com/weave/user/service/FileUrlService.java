package com.weave.user.service;

import com.weave.file.service.FileService;
import com.weave.redis.annotation.RedisCacheable;
import com.weave.redis.constant.CacheKey;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;

/**
 * 头像/文件预签名 URL 服务。
 * <p>
 * 缓存留在业务服务层，文件 starter 不依赖 Redis。
 */
@Service
@RequiredArgsConstructor
public class FileUrlService {

    private final FileService fileService;

    @RedisCacheable(value = CacheKey.FILE_URL, key = "#objectName")
    public String getFileUrl(String objectName, int expiry) {
        return fileService.getFileUrl(objectName, expiry);
    }

    public Map<String, String> getFileUrls(List<String> objectNames, int expiry) {
        return fileService.getFileUrls(objectNames, expiry);
    }
}
