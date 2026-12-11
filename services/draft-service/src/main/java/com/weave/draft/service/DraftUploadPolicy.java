package com.weave.draft.service;

import com.weave.draft.config.DirectUploadProperties;
import com.weave.draft.exception.BusinessException;
import com.weave.draft.model.enums.DraftApiStatus;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * 草稿直传的对象 Key 与类型/大小策略。
 * <p>
 * 单次 PUT 与分片上传两条链路必须生成同样格式的 Key、用同一套白名单校验，
 * 否则保存草稿时的归属校验会把另一条链路生成的对象判为越权。
 */
@Component
@RequiredArgsConstructor
public class DraftUploadPolicy {

    private static final DateTimeFormatter MONTH_FORMATTER = DateTimeFormatter.ofPattern("yyyyMM");

    /**
     * 允许的类型与对象 Key 扩展名映射
     */
    private static final Map<String, String> EXTENSIONS = Map.ofEntries(
            Map.entry("image/jpeg", "jpg"),
            Map.entry("image/png", "png"),
            Map.entry("video/mp4", "mp4")
    );

    private final DirectUploadProperties properties;

    /**
     * 对象 Key 前缀，保证以 {@code /} 结尾
     */
    private String prefix() {
        String prefix = properties.getKeyPrefix();
        if (!StringUtils.hasText(prefix)) {
            return "res/";
        }
        return prefix.endsWith("/") ? prefix : prefix + "/";
    }

    /**
     * 生成对象 Key：{prefix}{userId}/{yyyyMM}/{uuid}.{ext}
     */
    public String buildObjectName(Long userId, String contentType) {
        String extension = EXTENSIONS.get(contentType);
        if (extension == null) {
            throw new BusinessException(DraftApiStatus.INVALID_FILE_TYPE);
        }
        return prefix() + userId + "/"
                + YearMonth.now().format(MONTH_FORMATTER) + "/"
                + UUID.randomUUID().toString().replace("-", "")
                + "." + extension;
    }

    /**
     * 归一化 MIME 类型：去空白、小写、去掉 {@code ;} 之后的参数
     */
    public String normalizeContentType(String contentType) {
        if (contentType == null) {
            return null;
        }
        String normalized = contentType.trim().toLowerCase(Locale.ROOT);
        int semicolon = normalized.indexOf(';');
        return semicolon >= 0 ? normalized.substring(0, semicolon).trim() : normalized;
    }

    /**
     * 校验 MIME 类型是否在白名单内。
     */
    public void validateType(String contentType) {
        if (!isImage(contentType) && !isVideo(contentType)) {
            throw new BusinessException(DraftApiStatus.INVALID_FILE_TYPE);
        }
    }

    /**
     * 校验类型与大小；size 为对象存储 stat 返回的实测字节数。
     */
    public void validateTypeAndSize(String contentType, long size) {
        boolean image = isImage(contentType);
        if (!image && !isVideo(contentType)) {
            throw new BusinessException(DraftApiStatus.INVALID_FILE_TYPE);
        }
        long maxBytes = image
                ? properties.getMaxImageSize().toBytes()
                : properties.getMaxVideoSize().toBytes();
        if (size <= 0) {
            throw new BusinessException(DraftApiStatus.FILE_EMPTY);
        }
        if (size > maxBytes) {
            throw new BusinessException(DraftApiStatus.FILE_TOO_LARGE);
        }
    }

    private boolean isImage(String contentType) {
        return contentType != null && properties.getAllowedImageTypes().contains(contentType);
    }

    private boolean isVideo(String contentType) {
        return contentType != null && properties.getAllowedVideoTypes().contains(contentType);
    }

    /**
     * 是否为直传前缀下的受管 Key
     */
    public boolean isManagedKey(String objectName) {
        return objectName != null && objectName.startsWith(prefix());
    }

    /**
     * 是否属于指定用户
     */
    public boolean isOwnedBy(String objectName, Long userId) {
        return objectName != null && userId != null
                && objectName.startsWith(prefix() + userId + "/");
    }
}
