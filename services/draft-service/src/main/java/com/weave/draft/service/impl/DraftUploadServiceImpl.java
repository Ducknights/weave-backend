package com.weave.draft.service.impl;

import com.weave.draft.config.DirectUploadProperties;
import com.weave.draft.exception.BusinessException;
import com.weave.draft.mapper.DraftUploadRecordMapper;
import com.weave.draft.model.entity.DraftUploadRecord;
import com.weave.draft.model.enums.DraftApiStatus;
import com.weave.draft.model.vo.FileObjectInfo;
import com.weave.draft.model.vo.PresignFileVo;
import com.weave.draft.service.DraftUploadPolicy;
import com.weave.draft.service.DraftUploadService;
import com.weave.minio.util.MinioUtil;
import com.weave.model.constant.Header;
import io.minio.StatObjectResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.util.CollectionUtils;
import org.springframework.util.StringUtils;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 草稿资源直传服务实现。
 * <p>
 * 上传流程：presign 生成最终 Key 并登记 PENDING → 浏览器 PUT 直传 →
 * 保存草稿时 validateResources 校验并标记 REFERENCED。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class DraftUploadServiceImpl implements DraftUploadService {

    // 批量清理数量
    private static final int CLEANUP_BATCH_SIZE = 200;

    private static final String STATUS_PENDING = "PENDING";

    private final MinioUtil minioUtil;
    private final DirectUploadProperties properties;
    private final DraftUploadRecordMapper uploadRecordMapper;
    private final DraftUploadPolicy policy;

    /**
     * 生成直传 URL 及登记上传任务。
     */
    @Override
    public List<PresignFileVo> presign(Long userId, List<String> contentTypes) {
        List<String> normalizedTypes = new ArrayList<>(contentTypes.size());
        for (String rawContentType : contentTypes) {
            // 归一化内容类型
            String contentType = policy.normalizeContentType(rawContentType);
            // 校验内容类型
            policy.validateType(contentType);
            normalizedTypes.add(contentType);
        }

        // 直传 URL 有效期（秒）
        int expiry = (int) properties.getPresignExpiry().toSeconds();
        List<PresignFileVo> result = new ArrayList<>(normalizedTypes.size());
        for (String contentType : normalizedTypes) {
            // 生成最终的文件名
            String objectName = policy.buildObjectName(userId, contentType);
            // 生成预签名 PUT URL
            String uploadUrl = minioUtil.presignPut(objectName, contentType, expiry);
            // 登记上传任务
            uploadRecordMapper.insert(DraftUploadRecord.builder()
                    .userId(userId)
                    .objectName(objectName)
                    .contentType(contentType)
                    .status(STATUS_PENDING)
                    .createdTime(LocalDateTime.now())
                    .updatedTime(LocalDateTime.now())
                    .build());
            // 构建预签名 PUT 响应
            result.add(PresignFileVo.builder()
                    .objectName(objectName)
                    .uploadUrl(uploadUrl)
                    .headers(Map.of(Header.CONTENT_TYPE, contentType))
                    .expiresIn(expiry)
                    .build());
            log.info("生成直传 URL: userId={}, objectName={}, contentType={}",
                    userId, objectName, contentType);
        }
        return result;
    }

    /**
     * 校验直传资源并标记已引用。
     */
    @Override
    public Map<String, FileObjectInfo> validateResources(Long userId, List<String> objectNames) {
        if (CollectionUtils.isEmpty(objectNames)) {
            return Map.of();
        }
        if (userId == null) {
            throw new BusinessException(DraftApiStatus.UNAUTHORIZED);
        }

        Map<String, FileObjectInfo> result = new HashMap<>();
        for (String objectName : objectNames) {
            if (!StringUtils.hasText(objectName)) {
                continue;
            }
            if (objectName.contains("..")) {
                throw new BusinessException(DraftApiStatus.FILE_PATH_INVALID);
            }
            if (!policy.isOwnedBy(objectName, userId)) {
                throw new BusinessException(DraftApiStatus.FILE_ACCESS_DENIED);
            }
            // 获取文件元信息
            StatObjectResponse stat = minioUtil.statObject(objectName);
            if (stat == null) {
                throw new BusinessException(DraftApiStatus.FILE_NOT_FOUND);
            }
            // 归一化内容类型
            String contentType = policy.normalizeContentType(stat.contentType());
            try {
                policy.validateTypeAndSize(contentType, stat.size());
            } catch (BusinessException e) {
                // 类型/大小不合规，直接删除，避免占用存储
                minioUtil.deleteFile(objectName);
                throw e;
            }
            result.put(objectName, new FileObjectInfo(objectName, stat.size(), contentType));
        }
        return result;
    }

    /**
     * 标记直传资源为已引用。
     */
    @Override
    public void markReferenced(Long userId, List<String> objectNames, Map<String, FileObjectInfo> infos) {
        if (userId == null || CollectionUtils.isEmpty(objectNames) || CollectionUtils.isEmpty(infos)) {
            return;
        }
        for (String objectName : objectNames) {
            if (infos.get(objectName) == null) {
                continue;
            }
            uploadRecordMapper.markReferenced(objectName, userId);
        }
    }

    /**
     * 标记直传资源为未引用。
     */
    @Override
    public void markUnreferenced(Long userId, List<String> objectNames) {
        if (userId == null || CollectionUtils.isEmpty(objectNames)) {
            return;
        }
        for (String objectName : objectNames) {
            if (!StringUtils.hasText(objectName)
                    || !policy.isManagedKey(objectName)
                    || !policy.isOwnedBy(objectName, userId)) {
                continue;
            }
            uploadRecordMapper.markUnreferenced(objectName, userId);
        }
    }

    /**
     * 清理未被引用的直传文件。
     */
    @Override
    public int cleanupExpired() {
        // 计算截止时间(当前时间减去保留期限)
        LocalDateTime deadline = LocalDateTime.now().minus(properties.getRetention());
        int total = 0;
        while (true) {
            List<DraftUploadRecord> rows = uploadRecordMapper.selectExpiredPending(deadline, CLEANUP_BATCH_SIZE);
            if (CollectionUtils.isEmpty(rows)) {
                break;
            }
            for (DraftUploadRecord row : rows) {
                boolean deleted = minioUtil.deleteFile(row.getObjectName());
                if (!deleted) {
                    log.warn("清理直传文件失败或文件已不存在: {}", row.getObjectName());
                }
                uploadRecordMapper.deleteById(row.getId());
                total++;
            }
            if (rows.size() < CLEANUP_BATCH_SIZE) {
                break;
            }
        }
        if (total > 0) {
            log.info("清理未被引用的直传文件完成，共 {} 个", total);
        }
        return total;
    }
}
