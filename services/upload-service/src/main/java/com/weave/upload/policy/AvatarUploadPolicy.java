package com.weave.upload.policy;

import com.weave.model.model.dto.file.UploadPurpose;
import com.weave.upload.config.AvatarUploadProperties;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.Map;
import java.util.Set;

/**
 * 头像对象 Key 与类型/大小策略。
 * <p>
 * Key 形状 {@code {prefix}{userId}/{uuid}.{ext}}，不带月份段；只支持单次 PUT。
 */
@Component
@RequiredArgsConstructor
public class AvatarUploadPolicy extends AbstractUploadPolicy {

    private static final int DEFAULT_EXPIRY_SECONDS = 300;

    private static final int MAX_EXPIRY_SECONDS = 7 * 24 * 60 * 60;

    private static final Map<String, String> EXTENSIONS = Map.of(
            "image/jpeg", "jpg",
            "image/png", "png",
            "image/webp", "webp",
            "image/gif", "gif"
    );

    private final AvatarUploadProperties properties;

    @Override
    public UploadPurpose purpose() {
        return UploadPurpose.AVATAR;
    }

    @Override
    public boolean enabled() {
        return properties.isEnabled();
    }

    @Override
    public boolean supportsMultipart() {
        return false;
    }

    @Override
    public int presignExpirySeconds() {
        Duration expiry = properties.getPresignExpiry();
        if (expiry == null) {
            return DEFAULT_EXPIRY_SECONDS;
        }
        long seconds = expiry.toSeconds();
        if (seconds < 1) {
            return DEFAULT_EXPIRY_SECONDS;
        }
        return (int) Math.min(seconds, MAX_EXPIRY_SECONDS);
    }

    @Override
    public String buildObjectName(Long userId, String contentType) {
        String extension = extensionOf(contentType);
        return prefix() + userId + "/" + newObjectId() + "." + extension;
    }

    @Override
    protected Map<String, String> extensions() {
        return EXTENSIONS;
    }

    @Override
    protected Set<String> allowedTypes() {
        return properties.getAllowedTypes() == null ? Set.of() : properties.getAllowedTypes();
    }

    @Override
    protected String prefix() {
        return normalizePrefix(properties.getKeyPrefix(), "avatar/");
    }

    @Override
    protected long maxBytesFor(String contentType) {
        return properties.getMaxSize().toBytes();
    }
}
