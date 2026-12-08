package com.weave.model.model.dto.file;

import java.util.List;

/**
 * 提交分片清单，完成分片上传。
 *
 * @param userId     调用方已鉴权的用户 ID
 * @param objectName 对象 Key
 * @param uploadId   分片会话 ID
 * @param parts      已上传分片清单
 */
public record MultipartCompleteRequest(Long userId, String objectName, String uploadId,
                                       List<MultipartCompletedPart> parts) {
}
