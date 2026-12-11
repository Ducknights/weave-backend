package com.weave.upload.controller;

import com.weave.model.model.dto.file.FilePresignItem;
import com.weave.model.model.dto.file.FilePresignRequest;
import com.weave.model.model.dto.file.MultipartAbortRequest;
import com.weave.model.model.dto.file.MultipartCompleteRequest;
import com.weave.model.model.dto.file.MultipartInitRequest;
import com.weave.model.model.dto.file.MultipartInitResult;
import com.weave.model.model.dto.file.MultipartPartItem;
import com.weave.model.model.dto.file.MultipartPartsRequest;
import com.weave.model.model.dto.file.UploadPurpose;
import com.weave.upload.policy.UploadPolicy;
import com.weave.upload.policy.UploadPolicyRegistry;
import com.weave.upload.service.UploadSignService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 内部签发接口。
 * <p>
 * 只暴露给内容服务（草稿）与用户服务（头像），不经过网关；调用方需带内部密钥头。
 * 返回值是裸 DTO 而不是 ApiResult，和仓库里其它内部 Feign 接口（如 {@code /api/user/info/batch}）保持一致。
 */
@Slf4j
@RestController
@RequestMapping("/internal/file")
@RequiredArgsConstructor
public class InternalFileController {

    private final UploadSignService uploadSignService;
    private final UploadPolicyRegistry policyRegistry;

    /**
     * 申请单次 PUT 直传 URL（批量）
     */
    @PostMapping("/presign")
    public List<FilePresignItem> presign(@RequestBody FilePresignRequest request) {
        return uploadSignService.presign(request);
    }

    /**
     * 初始化分片上传
     */
    @PostMapping("/multipart/init")
    public MultipartInitResult initMultipart(@RequestBody MultipartInitRequest request) {
        return uploadSignService.initMultipart(request);
    }

    /**
     * 批量申请分片 URL
     */
    @PostMapping("/multipart/parts")
    public List<MultipartPartItem> signParts(@RequestBody MultipartPartsRequest request) {
        return uploadSignService.signParts(request);
    }

    /**
     * 提交分片清单
     */
    @PostMapping("/multipart/complete")
    public String completeMultipart(@RequestBody MultipartCompleteRequest request) {
        return uploadSignService.completeMultipart(request);
    }

    /**
     * 放弃分片上传
     */
    @PostMapping("/multipart/abort")
    public void abortMultipart(@RequestBody MultipartAbortRequest request) {
        uploadSignService.abortMultipart(request);
    }

    /**
     * 生效中的策略快照——用于和业务服务的验收配置对比，排查「签发通过但保存被拒」这类问题
     */
    @GetMapping("/policies")
    public Map<String, Object> policies() {
        Map<String, Object> result = new LinkedHashMap<>();
        for (UploadPurpose purpose : UploadPurpose.values()) {
            UploadPolicy policy = policyRegistry.get(purpose);
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("enabled", policy.enabled());
            item.put("supportsMultipart", policy.supportsMultipart());
            item.put("presignExpirySeconds", policy.presignExpirySeconds());
            result.put(purpose.name(), item);
        }
        return result;
    }

    /**
     * 存活探针（Nacos 之外的手工验证用）
     */
    @GetMapping("/health")
    public String health() {
        return "upload-service ok";
    }
}
