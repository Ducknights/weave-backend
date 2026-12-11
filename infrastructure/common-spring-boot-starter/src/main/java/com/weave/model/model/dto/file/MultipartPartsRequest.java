package com.weave.model.model.dto.file;

import java.util.List;

/**
 * 批量申请分片上传 URL。
 *
 * @param userId      调用方已鉴权的用户 ID
 * @param objectName  分片会话对应的对象 Key
 * @param uploadId    分片会话 ID
 * @param partNumbers 本批要签名的分片号（从 1 开始）
 */
public record MultipartPartsRequest(Long userId, String objectName, String uploadId,
                                    List<Integer> partNumbers) {
}
