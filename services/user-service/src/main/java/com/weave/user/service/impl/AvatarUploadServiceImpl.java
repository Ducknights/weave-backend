package com.weave.user.service.impl;

import com.weave.minio.util.MinioUtil;
import com.weave.model.model.dto.UserBriefDto;
import com.weave.model.model.dto.file.FilePresignItem;
import com.weave.model.model.dto.file.FilePresignRequest;
import com.weave.model.model.dto.file.UploadPurpose;
import com.weave.user.config.AvatarUploadProperties;
import com.weave.user.exception.BusinessException;
import com.weave.user.feign.UploadFeignClient;
import com.weave.user.model.dto.AvatarPresignDto;
import com.weave.user.model.dto.UpdateUserInfoDto;
import com.weave.user.model.eunms.UserApiStatus;
import com.weave.user.model.vo.AvatarPresignVo;
import com.weave.user.service.AvatarUploadService;
import com.weave.user.service.UserInfoService;
import feign.FeignException;
import io.minio.StatObjectResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.util.List;
import java.util.Locale;

/**
 * 头像直传服务实现。
 * <p>
 * 头像不走分片：客户端裁切 + 压缩后通常只有几十 KB，单次 PUT 足够。
 * 直传之后服务端不再持有字节，因此客户端压缩是保证体积的主要手段，
 * 服务端在 confirm 时用 {@code statObject} 复核大小与类型兜底。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AvatarUploadServiceImpl implements AvatarUploadService {

    private final MinioUtil minioUtil;
    private final UserInfoService userInfoService;
    private final AvatarUploadProperties properties;
    private final UploadFeignClient uploadFeignClient;

    @Override
    public AvatarPresignVo presign(Long userId, AvatarPresignDto dto) {
        if (!properties.isEnabled()) {
            throw new BusinessException(UserApiStatus.AVATAR_UPLOAD_DISABLED);
        }
        if (userId == null) {
            throw new BusinessException(UserApiStatus.UNAUTHORIZED);
        }
        if (dto == null) {
            throw new BusinessException(UserApiStatus.INVALID_PARAM);
        }

        String contentType = normalizeContentType(dto.getContentType());
        long size = dto.getSize() == null ? -1L : dto.getSize();
        // 本地先校验一次：给出明确错误，也少一次无效的跨服务调用
        validateTypeAndSize(contentType, size);

        // 对象 Key 与预签名 URL 都由 upload-service 签发（头像 Key 规则只存在于那里）
        List<FilePresignItem> items;
        try {
            items = uploadFeignClient.presign(new FilePresignRequest(
                    userId, List.of(contentType), UploadPurpose.AVATAR));
        } catch (FeignException e) {
            throw translate(e);
        }
        if (items == null || items.size() != 1) {
            log.error("upload-service 返回头像签名数量异常: {}", items == null ? "null" : items.size());
            throw new BusinessException(UserApiStatus.AVATAR_UPLOAD_UNAVAILABLE);
        }
        FilePresignItem item = items.get(0);

        log.info("生成头像直传 URL: userId={}, objectName={}, contentType={}, size={}",
                userId, item.objectName(), contentType, size);

        return AvatarPresignVo.builder()
                .objectName(item.objectName())
                .uploadUrl(item.uploadUrl())
                .method("PUT")
                .headers(item.headers())
                .expiresIn(item.expiresIn())
                .build();
    }

    /**
     * 把 upload-service 的 HTTP 错误翻译成用户侧错误码
     */
    private BusinessException translate(FeignException e) {
        return switch (e.status()) {
            case 400 -> new BusinessException(UserApiStatus.AVATAR_FORMAT_ERROR);
            case 401 -> new BusinessException(UserApiStatus.UNAUTHORIZED);
            case 403 -> new BusinessException(UserApiStatus.NOT_OWNER);
            case 429 -> new BusinessException(UserApiStatus.FILE_UPLOAD_FAILED);
            case 503 -> new BusinessException(UserApiStatus.AVATAR_UPLOAD_DISABLED);
            default -> new BusinessException(UserApiStatus.AVATAR_UPLOAD_UNAVAILABLE);
        };
    }

    @Override
    public String confirm(Long userId, String objectName) {
        if (!properties.isEnabled()) {
            throw new BusinessException(UserApiStatus.AVATAR_UPLOAD_DISABLED);
        }
        if (userId == null) {
            throw new BusinessException(UserApiStatus.UNAUTHORIZED);
        }
        if (!StringUtils.hasText(objectName) || objectName.contains("..")) {
            throw new BusinessException(UserApiStatus.INVALID_PARAM);
        }
        if (!isOwnedBy(objectName, userId)) {
            throw new BusinessException(UserApiStatus.NOT_OWNER);
        }

        StatObjectResponse stat = minioUtil.statObject(objectName);
        if (stat == null) {
            throw new BusinessException(UserApiStatus.AVATAR_NOT_UPLOADED);
        }

        try {
            validateTypeAndSize(normalizeContentType(stat.contentType()), stat.size());
        } catch (BusinessException e) {
            // 不合规的文件直接删除，避免占用存储
            minioUtil.deleteFile(objectName);
            throw e;
        }

        String previous = currentAvatar(userId);
        userInfoService.updateUser(UpdateUserInfoDto.builder()
                .id(userId)
                .avatar(objectName)
                .build());

        deletePreviousAvatar(previous, objectName, userId);

        log.info("头像直传确认完成: userId={}, objectName={}, size={}",
                userId, objectName, stat.size());
        return objectName;
    }

    private void validateTypeAndSize(String contentType, long size) {
        if (contentType == null || !properties.getAllowedTypes().contains(contentType)) {
            throw new BusinessException(UserApiStatus.AVATAR_FORMAT_ERROR);
        }
        if (size <= 0) {
            throw new BusinessException(UserApiStatus.FILE_EMPTY);
        }
        if (size > properties.getMaxSize().toBytes()) {
            throw new BusinessException(UserApiStatus.AVATAR_SIZE_TOO_LARGE);
        }
    }

    private boolean isOwnedBy(String objectName, Long userId) {
        return objectName.startsWith(prefix() + userId + "/");
    }

    private String prefix() {
        String prefix = properties.getKeyPrefix();
        if (!StringUtils.hasText(prefix)) {
            return "avatar/";
        }
        return prefix.endsWith("/") ? prefix : prefix + "/";
    }

    private String normalizeContentType(String contentType) {
        if (contentType == null) {
            return null;
        }
        String normalized = contentType.trim().toLowerCase(Locale.ROOT);
        int semicolon = normalized.indexOf(';');
        return semicolon >= 0 ? normalized.substring(0, semicolon).trim() : normalized;
    }

    /**
     * 读取当前头像路径，失败不影响主流程。
     */
    private String currentAvatar(Long userId) {
        try {
            UserBriefDto user = userInfoService.getUserBriefDtoById(userId);
            return user == null ? null : user.getAvatar();
        } catch (Exception e) {
            log.warn("读取用户当前头像失败，跳过头像清理: userId={}", userId, e);
            return null;
        }
    }

    /**
     * 删除被替换掉的旧头像，避免换头像累积孤儿对象。
     * <p>
     * 只删本用户前缀下的对象；历史头像（根路径 UUID）与默认头像不动。
     */
    private void deletePreviousAvatar(String previous, String current, Long userId) {
        if (!StringUtils.hasText(previous) || previous.equals(current) || !isOwnedBy(previous, userId)) {
            return;
        }
        try {
            if (minioUtil.deleteFile(previous)) {
                log.info("已删除旧头像: userId={}, objectName={}", userId, previous);
            }
        } catch (Exception e) {
            log.warn("删除旧头像失败（不影响本次更新）: userId={}, objectName={}", userId, previous, e);
        }
    }
}