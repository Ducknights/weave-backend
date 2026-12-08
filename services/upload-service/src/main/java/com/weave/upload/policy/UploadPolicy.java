package com.weave.upload.policy;

import com.weave.model.model.dto.file.UploadPurpose;

/**
 * 上传策略：一个「用途」对应一套对象 Key 布局、允许类型与大小上限。
 * <p>
 * 这是整个上传服务唯一的策略出口——签发侧只有这一份真相。
 * 业务服务保存时的校验是独立的兜底（见内容服务的 DraftUploadValidator），
 * 刻意不回落成「每次都问上传服务」，以免把一次批量校验变成 N 次 RPC。
 */
public interface UploadPolicy {

    /**
     * 该策略负责的用途
     */
    UploadPurpose purpose();

    /**
     * 预签名 URL 有效期（秒）
     */
    int presignExpirySeconds();

    /**
     * 该用途当前是否允许签发（头像有独立开关）
     */
    boolean enabled();

    /**
     * 该用途是否支持分片上传
     */
    boolean supportsMultipart();

    /**
     * 生成对象 Key；类型不在白名单时抛 {@code INVALID_FILE_TYPE}
     */
    String buildObjectName(Long userId, String contentType);

    /**
     * 归一化 MIME：去空白、小写、去掉 {@code ;} 之后的参数
     */
    String normalizeContentType(String contentType);

    /**
     * 校验 MIME 类型是否在允许集合内（签发前只有类型，没有可信大小）
     */
    void validateType(String contentType);

    /**
     * 校验类型与大小（size 为客户端声明值，仅用于签发前预检）
     */
    void validateTypeAndSize(String contentType, long size);

    /**
     * 是否为该用途前缀下的受管 Key
     */
    boolean isManagedKey(String objectName);

    /**
     * 是否属于指定用户（{prefix}{userId}/...）
     */
    boolean isOwnedBy(String objectName, Long userId);
}
