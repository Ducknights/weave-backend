package com.weave.file.service.impl;

import com.weave.file.service.FileService;
import com.weave.minio.util.MinioUtil;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import java.io.InputStream;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 通用文件业务实现：只做对象上传/下载/删除/预签名
 * <p>
 * 预签名 URL 的缓存由使用方负责。
 */
@Slf4j
@RequiredArgsConstructor
public class FileServiceImpl implements FileService {

    private final MinioUtil minioUtil;

    /**
     * 生成文件名：UUID + 原始扩展名
     */
    private String generateFileName(String originalFilename) {
        String extension = "";
        if (originalFilename != null && originalFilename.contains(".")) {
            extension = originalFilename.substring(originalFilename.lastIndexOf("."));
        }
        return UUID.randomUUID() + extension;
    }

    @Override
    public String uploadBytes(byte[] data, String originalFilename, String contentType) {
        String objectName = generateFileName(originalFilename);
        return minioUtil.uploadBytes(objectName, data, contentType);
    }

    @Override
    public String uploadStream(InputStream inputStream, long size, String originalFilename, String contentType) {
        String objectName = generateFileName(originalFilename);
        return minioUtil.uploadStream(objectName, inputStream, size, contentType);
    }

    @Override
    public InputStream downloadFile(String objectName) {
        return minioUtil.getFile(objectName);
    }

    @Override
    public boolean deleteFile(String objectName) {
        return minioUtil.deleteFile(objectName);
    }

    @Override
    public String getFileUrl(String objectName, int expiry) {
        return minioUtil.getPresignedUrl(objectName, expiry);
    }

    @Override
    public Map<String, String> getFileUrls(List<String> objectNames, int expiry) {
        return objectNames.parallelStream()
                .filter(objectName -> objectName != null && !objectName.trim().isEmpty())
                .collect(HashMap::new, (map, objectName) -> {
                    try {
                        map.put(objectName, minioUtil.getPresignedUrl(objectName, expiry));
                    } catch (Exception e) {
                        log.warn("获取文件URL失败: {}", objectName, e);
                        map.put(objectName, null);
                    }
                }, HashMap::putAll);
    }
}
