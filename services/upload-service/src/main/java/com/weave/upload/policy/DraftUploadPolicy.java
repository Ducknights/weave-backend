package com.weave.upload.policy;

import com.weave.model.model.dto.file.UploadPurpose;
import com.weave.upload.config.DirectUploadProperties;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * 草稿资源的对象 Key 与类型/大小策略。
 * <p>
 * Key 形状 {@code {prefix}{userId}/{yyyyMM}/{uuid}.{ext}} 是内容服务验收时的**契约**：
 * 内容服务按 {@code prefix + userId + "/"} 判定归属，所以这里的前缀归一化规则必须与
 * 内容服务的 {@code DraftUploadValidator} 保持一致（都从同一个配置键读取）。
 */
@Component
@RequiredArgsConstructor
public class DraftUploadPolicy extends AbstractUploadPolicy {

    private static final DateTimeFormatter MONTH_FORMATTER = DateTimeFormatter.ofPattern("yyyyMM");

    private static final int MAX_EXPIRY_SECONDS = 7 * 24 * 60 * 60;

    /**
     * 允许的类型 → 扩展名。覆盖草稿支持的图片与视频类型，
     * 避免出现「类型校验通过但推导不出扩展名」的坑（旧实现 webp/gif 就是这样被拒的）。
     */
    private static final Map<String, String> EXTENSIONS = Map.ofEntries(
            Map.entry("image/jpeg", "jpg"),
            Map.entry("image/png", "png"),
            Map.entry("image/webp", "webp"),
            Map.entry("image/gif", "gif"),
            Map.entry("video/mp4", "mp4"),
            Map.entry("video/webm", "webm"),
            Map.entry("video/quicktime", "mov")
    );

    private final DirectUploadProperties properties;

    @Override
    public UploadPurpose purpose() {
        return UploadPurpose.DRAFT;
    }

    @Override
    public boolean enabled() {
        return properties.isEnabled();
    }

    @Override
    public boolean supportsMultipart() {
        return true;
    }

    @Override
    public int presignExpirySeconds() {
        Duration expiry = properties.getPresignExpiry();
        long seconds = expiry == null ? 600 : expiry.toSeconds();
        if (seconds < 1) {
            seconds = 600;
        }
        return (int) Math.min(seconds, MAX_EXPIRY_SECONDS);
    }

    @Override
    public String buildObjectName(Long userId, String contentType) {
        String extension = extensionOf(contentType);
        return prefix() + userId + "/"
                + YearMonth.now().format(MONTH_FORMATTER) + "/"
                + newObjectId() + "." + extension;
    }

    @Override
    protected Map<String, String> extensions() {
        return EXTENSIONS;
    }

    @Override
    protected Set<String> allowedTypes() {
        Set<String> allowed = new HashSet<>();
        if (properties.getAllowedImageTypes() != null) {
            allowed.addAll(properties.getAllowedImageTypes());
        }
        if (properties.getAllowedVideoTypes() != null) {
            allowed.addAll(properties.getAllowedVideoTypes());
        }
        return allowed;
    }

    @Override
    protected String prefix() {
        return normalizePrefix(properties.getKeyPrefix(), "res/");
    }

    @Override
    protected long maxBytesFor(String contentType) {
        boolean video = properties.getAllowedVideoTypes() != null
                && properties.getAllowedVideoTypes().contains(contentType);
        return video
                ? properties.getMaxVideoSize().toBytes()
                : properties.getMaxImageSize().toBytes();
    }
}
