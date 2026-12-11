package com.weave.upload.service;

import com.weave.model.model.dto.file.FilePresignItem;
import com.weave.model.model.dto.file.FilePresignRequest;
import com.weave.model.model.dto.file.MultipartAbortRequest;
import com.weave.model.model.dto.file.MultipartCompleteRequest;
import com.weave.model.model.dto.file.MultipartInitRequest;
import com.weave.model.model.dto.file.MultipartInitResult;
import com.weave.model.model.dto.file.MultipartPartItem;
import com.weave.model.model.dto.file.MultipartPartsRequest;

import java.util.List;

/**
 * 上传签发服务：所有直传 URL 的唯一签发入口。
 */
public interface UploadSignService {

    /**
     * 为一批文件签发单次 PUT 直传 URL
     */
    List<FilePresignItem> presign(FilePresignRequest request);

    /**
     * 初始化分片上传会话
     */
    MultipartInitResult initMultipart(MultipartInitRequest request);

    /**
     * 批量签发分片上传 URL
     */
    List<MultipartPartItem> signParts(MultipartPartsRequest request);

    /**
     * 提交分片清单，完成分片上传
     *
     * @return 最终对象 Key
     */
    String completeMultipart(MultipartCompleteRequest request);

    /**
     * 放弃分片上传（幂等）
     */
    void abortMultipart(MultipartAbortRequest request);
}
