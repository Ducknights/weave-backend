package com.weave.model.model.dto.file;

/**
 * 放弃分片上传，释放已上传的分片。
 *
 * @param userId     调用方已鉴权的用户 ID
 * @param objectName 对象 Key
 * @param uploadId   分片会话 ID
 */
public record MultipartAbortRequest(Long userId, String objectName, String uploadId) {
}
