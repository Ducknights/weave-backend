package com.weave.model.model.dto.file;

/**
 * 初始化分片上传。
 *
 * @param userId      调用方已鉴权的用户 ID
 * @param contentType 文件 MIME 类型
 * @param size        文件字节数（客户端声明，仅用于选择分片大小与阈值判定）
 * @param purpose     上传用途
 */
public record MultipartInitRequest(Long userId, String contentType, long size, UploadPurpose purpose) {
}
