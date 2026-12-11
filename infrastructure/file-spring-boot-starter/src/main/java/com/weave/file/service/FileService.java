package com.weave.file.service;

import java.io.InputStream;
import java.util.List;
import java.util.Map;

/**
 * 文件业务门面：通用上传、下载、删除、预签名 URL。
 * <p>
 * 不包含任何图片压缩、头像尺寸、允许类型等业务策略；
 * 具体策略由使用方（如 user-service 头像、draft-service 旧 multipart 接口）决定。
 */
public interface FileService {

    /**
     * 上传字节数组（调用方已完成压缩/转码）
     *
     * @param data             文件字节
     * @param originalFilename 原始文件名，仅用于提取扩展名
     * @param contentType      MIME 类型
     * @return 对象 Key
     */
    String uploadBytes(byte[] data, String originalFilename, String contentType);

    /**
     * 上传文件流（调用方负责关闭流）
     *
     * @param inputStream      文件流
     * @param size             字节数；未知时传 -1
     * @param originalFilename 原始文件名，仅用于提取扩展名
     * @param contentType      MIME 类型
     * @return 对象 Key
     */
    String uploadStream(InputStream inputStream, long size, String originalFilename, String contentType);

    /**
     * 下载文件
     */
    InputStream downloadFile(String objectName);

    /**
     * 删除文件
     */
    boolean deleteFile(String objectName);

    /**
     * 获取文件临时访问链接
     */
    String getFileUrl(String objectName, int expiry);

    /**
     * 批量获取文件临时访问链接
     *
     * @param objectNames 文件路径列表
     * @param expiry      有效期（秒）
     * @return 文件路径与预签名 URL 的映射
     */
    Map<String, String> getFileUrls(List<String> objectNames, int expiry);
}
