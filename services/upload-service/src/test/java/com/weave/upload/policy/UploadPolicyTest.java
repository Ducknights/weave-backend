package com.weave.upload.policy;

import com.weave.upload.config.DirectUploadProperties;
import com.weave.upload.config.AvatarUploadProperties;
import com.weave.upload.exception.BusinessException;
import com.weave.upload.model.enums.UploadApiStatus;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.util.unit.DataSize;

import java.time.Duration;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 签发侧策略测试：对象 Key 形状、类型白名单、大小上限、归属判定、有效期钳制。
 * 这些是内容服务/用户服务验收时依赖的契约，改动前必须先过这里。
 */
class UploadPolicyTest {

    private static final long MB = 1024L * 1024L;

    private DirectUploadProperties draftProperties() {
        DirectUploadProperties properties = new DirectUploadProperties();
        properties.setAllowedImageTypes(Set.of("image/jpeg", "image/png", "image/webp"));
        properties.setAllowedVideoTypes(Set.of("video/mp4", "video/quicktime"));
        properties.setMaxImageSize(DataSize.ofMegabytes(10));
        properties.setMaxVideoSize(DataSize.ofMegabytes(200));
        return properties;
    }

    @Test
    @DisplayName("草稿 Key 形状：res/{userId}/{yyyyMM}/{uuid}.{ext}")
    void draftKeyShape() {
        DraftUploadPolicy policy = new DraftUploadPolicy(draftProperties());

        String objectName = policy.buildObjectName(1001L, "image/png");

        assertTrue(objectName.matches("res/1001/\\d{6}/[0-9a-f]{32}\\.png"), objectName);
        assertTrue(policy.isManagedKey(objectName));
        assertTrue(policy.isOwnedBy(objectName, 1001L));
        assertFalse(policy.isOwnedBy(objectName, 1002L));
    }

    @Test
    @DisplayName("webp / gif 能推导扩展名（旧实现类型校验通过却推不出扩展名）")
    void draftExtensionMapping() {
        DraftUploadPolicy policy = new DraftUploadPolicy(draftProperties());

        assertTrue(policy.buildObjectName(1L, "image/webp").endsWith(".webp"));

        DirectUploadProperties withGif = draftProperties();
        withGif.setAllowedImageTypes(Set.of("image/jpeg", "image/gif"));
        assertTrue(new DraftUploadPolicy(withGif).buildObjectName(1L, "image/gif").endsWith(".gif"));
    }

    @Test
    @DisplayName("草稿类型白名单：不在配置集合内的类型被拒")
    void draftRejectsUnknownType() {
        DraftUploadPolicy policy = new DraftUploadPolicy(draftProperties());

        BusinessException ex = assertThrows(BusinessException.class,
                () -> policy.validateType("application/pdf"));
        assertEquals(UploadApiStatus.INVALID_FILE_TYPE, ex.getStatus());
    }

    @Test
    @DisplayName("草稿大小上限：图片 10MB / 视频 200MB 分档")
    void draftSizeLimits() {
        DraftUploadPolicy policy = new DraftUploadPolicy(draftProperties());

        policy.validateTypeAndSize("image/jpeg", 10 * MB);
        policy.validateTypeAndSize("video/mp4", 200 * MB);

        assertEquals(UploadApiStatus.FILE_TOO_LARGE,
                assertThrows(BusinessException.class,
                        () -> policy.validateTypeAndSize("image/jpeg", 10 * MB + 1)).getStatus());
        assertEquals(UploadApiStatus.FILE_EMPTY,
                assertThrows(BusinessException.class,
                        () -> policy.validateTypeAndSize("image/jpeg", 0)).getStatus());
    }

    @Test
    @DisplayName("预签名有效期被钳制在 7 天内")
    void draftExpiryClamped() {
        DirectUploadProperties properties = draftProperties();
        properties.setPresignExpiry(Duration.ofDays(30));
        assertEquals(7 * 24 * 60 * 60, new DraftUploadPolicy(properties).presignExpirySeconds());

        properties.setPresignExpiry(Duration.ZERO);
        assertEquals(600, new DraftUploadPolicy(properties).presignExpirySeconds());
    }

    @Test
    @DisplayName("头像 Key 形状：avatar/{userId}/{uuid}.{ext}，不带月份段")
    void avatarKeyShape() {
        AvatarUploadPolicy policy = new AvatarUploadPolicy(new AvatarUploadProperties());

        String objectName = policy.buildObjectName(7L, "image/jpeg");

        assertTrue(objectName.matches("avatar/7/[0-9a-f]{32}\\.jpg"), objectName);
        assertTrue(policy.isOwnedBy(objectName, 7L));
        assertFalse(policy.isOwnedBy(objectName, 8L));
    }

    @Test
    @DisplayName("头像只支持单次 PUT，且大小上限单档")
    void avatarLimitsAndMultipart() {
        AvatarUploadProperties properties = new AvatarUploadProperties();
        AvatarUploadPolicy policy = new AvatarUploadPolicy(properties);

        assertFalse(policy.supportsMultipart());
        assertEquals(UploadApiStatus.FILE_TOO_LARGE,
                assertThrows(BusinessException.class,
                        () -> policy.validateTypeAndSize("image/png", 3 * MB)).getStatus());
        assertEquals(UploadApiStatus.INVALID_FILE_TYPE,
                assertThrows(BusinessException.class,
                        () -> policy.validateType("video/mp4")).getStatus());

        properties.setEnabled(false);
        assertFalse(new AvatarUploadPolicy(properties).enabled());
    }
}
