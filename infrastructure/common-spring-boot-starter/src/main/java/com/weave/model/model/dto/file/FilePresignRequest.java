package com.weave.model.model.dto.file;

import java.util.List;

/**
 * 申请单次 PUT 直传 URL（进程内调用 upload-service 的入参）。
 *
 * @param userId       调用方已鉴权的用户 ID，upload-service 只信任该值并写入对象 Key
 * @param contentTypes 每个文件的 MIME 类型，长度即本次申请的数量
 * @param purpose      上传用途
 */
public record FilePresignRequest(Long userId, List<String> contentTypes, UploadPurpose purpose) {
}
