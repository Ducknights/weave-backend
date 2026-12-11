package com.weave.draft.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;
import org.springframework.util.unit.DataSize;

import java.time.Duration;
import java.util.Set;

/**
 * 草稿资源直传配置。
 * <p>
 * 对应配置前缀：{@code weave.file.direct-upload}
 */
@Data
@Component
@ConfigurationProperties(prefix = "weave.file.direct-upload")
public class DirectUploadProperties {

    /**
     * 预签名上传 URL 有效期
     */
    private Duration presignExpiry = Duration.ofMinutes(10);

    /**
     * 单张图片大小上限
     */
    private DataSize maxImageSize = DataSize.ofMegabytes(10);

    /**
     * 单个视频大小上限
     */
    private DataSize maxVideoSize = DataSize.ofMegabytes(200);

    /**
     * 大文件走分片直传的阈值；小于该值走单次 PUT
     */
    private DataSize multipartThreshold = DataSize.ofMegabytes(16);

    /**
     * 分片大小；S3/MinIO 要求除最后一片外不小于 5MB，配置更小的值会被抬到 5MB
     */
    private DataSize partSize = DataSize.ofMegabytes(5);

    /**
     * 单次签发分片 URL 的数量上限（与前端批量申请的批大小保持一致）
     */
    private int maxPartsPerBatch = 9;

    /**
     * 单文件允许的最大分片数；超过时自动增大分片，硬上限受 S3 语义约束为 10000
     */
    private int maxParts = 1000;

    /**
     * 对象 Key 前缀，最终格式：{prefix}{userId}/{yyyyMM}/{uuid}.{ext}
     */
    private String keyPrefix = "res/";

    /**
     * 允许的图片 MIME 类型
     */
    private Set<String> allowedImageTypes = Set.of(
            "image/jpeg", "image/png", "image/webp", "image/gif");

    /**
     * 允许的视频 MIME 类型
     */
    private Set<String> allowedVideoTypes = Set.of(
            "video/mp4", "video/webm", "video/quicktime");

    /**
     * 上传后未被草稿引用的记录保留时长；超时后删除对象与记录
     */
    private Duration retention = Duration.ofDays(7);
}
