package com.weave.draft.service.impl;

import com.weave.draft.config.DirectUploadProperties;
import com.weave.draft.exception.BusinessException;
import com.weave.draft.mapper.DraftUploadRecordMapper;
import com.weave.draft.model.dto.MultipartAbortDto;
import com.weave.draft.model.dto.MultipartCompleteDto;
import com.weave.draft.model.dto.MultipartInitDto;
import com.weave.draft.model.dto.MultipartPartDto;
import com.weave.draft.model.dto.MultipartPartsDto;
import com.weave.draft.model.entity.DraftUploadRecord;
import com.weave.draft.model.enums.DraftApiStatus;
import com.weave.draft.model.vo.MultipartInitVo;
import com.weave.draft.model.vo.MultipartPartVo;
import com.weave.draft.service.DraftChunkedUploadService;
import com.weave.draft.service.DraftUploadPolicy;
import com.weave.minio.util.MinioUtil;
import io.minio.StatObjectResponse;
import io.minio.messages.Part;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 草稿资源分片直传服务实现。
 * <p>
 * 流程：init 生成最终 Key 并开启分片会话 → 前端按 {@code partSize} 切片、分批申请分片 URL 后直传 →
 * complete 提交分片清单（服务端再校验一次大小/类型）。任一步失败可 abort 释放分片。
 * <p>
 * 与单次 PUT 共用 {@link DraftUploadPolicy}，因此两条链路生成的对象 Key 形状一致，
 * 保存草稿时 {@code validateResources} 都能正确判定归属。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class DraftChunkedUploadServiceImpl implements DraftChunkedUploadService {

    /**
     * S3/MinIO 规定：除最后一片外，每片不得小于 5MB
     */
    private static final long MIN_PART_SIZE = 5L * 1024 * 1024;

    /**
     * S3 硬上限：单次分片上传最多 10000 片
     */
    private static final int HARD_MAX_PARTS = 10_000;

    private static final long MIB = 1024L * 1024L;

    private static final String STATUS_PENDING = "PENDING";

    private final MinioUtil minioUtil;
    private final DirectUploadProperties properties;
    private final DraftUploadRecordMapper uploadRecordMapper;
    private final DraftUploadPolicy policy;

    @Override
    public MultipartInitVo init(Long userId, MultipartInitDto dto) {
        if (userId == null) {
            throw new BusinessException(DraftApiStatus.UNAUTHORIZED);
        }

        String contentType = policy.normalizeContentType(dto.getContentType());
        long size = dto.getSize() == null ? -1L : dto.getSize();
        policy.validateTypeAndSize(contentType, size);

        long threshold = properties.getMultipartThreshold() == null
                ? 0L : properties.getMultipartThreshold().toBytes();
        if (size < threshold) {
            throw new BusinessException(DraftApiStatus.MULTIPART_NOT_REQUIRED);
        }

        int maxParts = resolveMaxParts();
        long partSize = resolvePartSize(size, maxParts);
        long partCount = (size + partSize - 1) / partSize;
        if (partCount < 1 || partCount > HARD_MAX_PARTS) {
            throw new BusinessException(DraftApiStatus.TOO_MANY_PARTS);
        }

        String objectName = policy.buildObjectName(userId, contentType);
        String uploadId = minioUtil.createMultipartUpload(objectName, contentType);

        uploadRecordMapper.insert(DraftUploadRecord.builder()
                .userId(userId)
                .objectName(objectName)
                .fileSize(size)
                .contentType(contentType)
                .status(STATUS_PENDING)
                .createdTime(LocalDateTime.now())
                .updatedTime(LocalDateTime.now())
                .build());

        log.info("初始化分片直传: userId={}, objectName={}, contentType={}, size={}, partSize={}, partCount={}",
                userId, objectName, contentType, size, partSize, partCount);

        return MultipartInitVo.builder()
                .objectName(objectName)
                .uploadId(uploadId)
                .partSize(partSize)
                .partCount((int) partCount)
                .expiresIn((int) properties.getPresignExpiry().toSeconds())
                .build();
    }

    @Override
    public List<MultipartPartVo> signParts(Long userId, MultipartPartsDto dto) {
        requireLogin(userId);
        requireOwnership(dto.getObjectName(), userId);

        int batchLimit = Math.max(1, properties.getMaxPartsPerBatch());
        if (dto.getPartNumbers().size() > batchLimit) {
            throw new BusinessException(DraftApiStatus.TOO_MANY_PARTS);
        }

        int expiry = (int) properties.getPresignExpiry().toSeconds();
        List<MultipartPartVo> result = new ArrayList<>(dto.getPartNumbers().size());
        for (Integer partNumber : dto.getPartNumbers()) {
            if (partNumber > HARD_MAX_PARTS) {
                throw new BusinessException(DraftApiStatus.INVALID_PARAM);
            }
            result.add(MultipartPartVo.builder()
                    .partNumber(partNumber)
                    .uploadUrl(minioUtil.presignUploadPart(
                            dto.getObjectName(), dto.getUploadId(), partNumber, expiry))
                    .method("PUT")
                    .headers(Map.of())
                    .expiresIn(expiry)
                    .build());
        }
        return result;
    }

    @Override
    public String complete(Long userId, MultipartCompleteDto dto) {
        requireLogin(userId);
        requireOwnership(dto.getObjectName(), userId);

        List<Part> parts = new ArrayList<>(dto.getParts().size());
        for (MultipartPartDto part : dto.getParts()) {
            parts.add(new Part(part.getPartNumber(), normalizeEtag(part.getEtag())));
        }

        String objectName = dto.getObjectName();
        try {
            minioUtil.completeMultipartUpload(objectName, dto.getUploadId(), parts);
        } catch (RuntimeException e) {
            // uploadId 过期/不属于该对象/分片缺失都会走到这里，统一按会话无效处理
            log.warn("提交分片失败，uploadId 可能已失效: objectName={}", objectName, e);
            throw new BusinessException(DraftApiStatus.MULTIPART_SESSION_INVALID);
        }

        // 服务端再校验一次：客户端声明的大小/类型不可信，以对象存储中的实际值为准
        StatObjectResponse stat = minioUtil.statObject(objectName);
        if (stat == null) {
            throw new BusinessException(DraftApiStatus.FILE_NOT_FOUND);
        }
        try {
            policy.validateTypeAndSize(
                    policy.normalizeContentType(stat.contentType()), stat.size());
        } catch (BusinessException e) {
            log.warn("分片上传结果不合规，已删除对象: objectName={}, size={}, contentType={}",
                    objectName, stat.size(), stat.contentType());
            minioUtil.deleteFile(objectName);
            uploadRecordMapper.deleteByObjectName(objectName, userId);
            throw e;
        }

        log.info("分片直传完成: objectName={}, size={}, parts={}",
                objectName, stat.size(), parts.size());
        return objectName;
    }

    @Override
    public void abort(Long userId, MultipartAbortDto dto) {
        requireLogin(userId);
        requireOwnership(dto.getObjectName(), userId);

        try {
            minioUtil.abortMultipartUpload(dto.getObjectName(), dto.getUploadId());
        } catch (RuntimeException e) {
            // 会话已过期或已 complete：abort 视为幂等，只需保证登记记录被清掉
            log.warn("放弃分片上传失败（可能已失效或已完成）: objectName={}", dto.getObjectName(), e);
        }
        // 对象未落盘时删掉登记记录；已 complete 的场景由清理任务按引用状态处理
        uploadRecordMapper.deleteByObjectName(dto.getObjectName(), userId);
        log.info("已放弃分片直传: userId={}, objectName={}", userId, dto.getObjectName());
    }

    private void requireLogin(Long userId) {
        if (userId == null) {
            throw new BusinessException(DraftApiStatus.UNAUTHORIZED);
        }
    }

    private void requireOwnership(String objectName, Long userId) {
        if (objectName.contains("..")) {
            throw new BusinessException(DraftApiStatus.FILE_PATH_INVALID);
        }
        if (!policy.isOwnedBy(objectName, userId)) {
            throw new BusinessException(DraftApiStatus.FILE_ACCESS_DENIED);
        }
    }

    /**
     * 分片大小：不小于 5MB、不小于配置值，并在分片数超过上限时自动抬大。
     */
    private long resolvePartSize(long fileSize, int maxParts) {
        long configured = properties.getPartSize() == null
                ? MIN_PART_SIZE : properties.getPartSize().toBytes();
        long minimum = Math.max(MIN_PART_SIZE, configured);
        long needed = (fileSize + maxParts - 1) / maxParts;
        long partSize = Math.max(minimum, roundUpToMiB(needed));
        return Math.min(partSize, Integer.MAX_VALUE);
    }

    private int resolveMaxParts() {
        int configured = properties.getMaxParts();
        if (configured < 1) {
            return 1;
        }
        return Math.min(configured, HARD_MAX_PARTS);
    }

    private long roundUpToMiB(long bytes) {
        return (bytes + MIB - 1) / MIB * MIB;
    }

    /**
     * 归一化 ETag：去掉两端的双引号后重新包上，保证提交给 MinIO 的形式稳定。
     */
    private String normalizeEtag(String etag) {
        String value = etag.trim();
        if (value.startsWith("\"")) {
            value = value.substring(1);
        }
        if (value.endsWith("\"")) {
            value = value.substring(0, value.length() - 1);
        }
        return "\"" + value + "\"";
    }
}
