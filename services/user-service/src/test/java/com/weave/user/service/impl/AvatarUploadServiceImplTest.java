package com.weave.user.service.impl;

import com.weave.minio.util.MinioUtil;
import com.weave.model.model.dto.UserBriefDto;
import com.weave.user.config.AvatarUploadProperties;
import com.weave.user.exception.BusinessException;
import com.weave.user.model.dto.AvatarPresignDto;
import com.weave.user.model.dto.UpdateUserInfoDto;
import com.weave.user.model.eunms.UserApiStatus;
import com.weave.user.model.vo.AvatarPresignVo;
import com.weave.user.service.UserInfoService;
import io.minio.StatObjectResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AvatarUploadServiceImplTest {

    private MinioUtil minioUtil;
    private UserInfoService userInfoService;
    private AvatarUploadProperties properties;
    private AvatarUploadServiceImpl service;

    @BeforeEach
    void setUp() {
        minioUtil = mock(MinioUtil.class);
        userInfoService = mock(UserInfoService.class);
        properties = new AvatarUploadProperties();
        service = new AvatarUploadServiceImpl(minioUtil, userInfoService, properties);
        when(minioUtil.presignPut(anyString(), anyString(), anyInt()))
                .thenReturn("http://localhost:9000/avatar-upload");
    }

    @Test
    void presignShouldGenerateOwnedKey() {
        AvatarPresignVo vo = service.presign(1001L, image("a.png", 1024L));

        assertTrue(vo.getObjectName().startsWith("avatar/1001/"));
        assertTrue(vo.getObjectName().endsWith(".png"));
        assertEquals("PUT", vo.getMethod());
        assertEquals("image/png", vo.getHeaders().get("Content-Type"));
        assertEquals("http://localhost:9000/avatar-upload", vo.getUploadUrl());
        assertEquals(300, vo.getExpiresIn());
    }

    @Test
    void presignShouldRejectUnsupportedType() {
        AvatarPresignDto dto = new AvatarPresignDto();
        dto.setContentType("image/svg+xml");
        dto.setSize(1024L);

        BusinessException ex = assertThrows(BusinessException.class,
                () -> service.presign(1L, dto));
        assertEquals(UserApiStatus.AVATAR_FORMAT_ERROR, ex.getStatus());
    }

    @Test
    void presignShouldRejectOversize() {
        BusinessException ex = assertThrows(BusinessException.class,
                () -> service.presign(1L, image("a.jpg", 3L * 1024 * 1024)));
        assertEquals(UserApiStatus.AVATAR_SIZE_TOO_LARGE, ex.getStatus());
    }

    @Test
    void presignShouldRejectWhenDisabled() {
        properties.setEnabled(false);

        BusinessException ex = assertThrows(BusinessException.class,
                () -> service.presign(1L, image("a.jpg", 1024L)));
        assertEquals(UserApiStatus.AVATAR_UPLOAD_DISABLED, ex.getStatus());
    }

    @Test
    void confirmShouldRejectAnotherUsersKey() {
        BusinessException ex = assertThrows(BusinessException.class,
                () -> service.confirm(2L, "avatar/1/a.jpg"));
        assertEquals(UserApiStatus.NOT_OWNER, ex.getStatus());
    }

    @Test
    void confirmShouldRejectMissingObject() {
        when(minioUtil.statObject("avatar/1/a.jpg")).thenReturn(null);

        BusinessException ex = assertThrows(BusinessException.class,
                () -> service.confirm(1L, "avatar/1/a.jpg"));
        assertEquals(UserApiStatus.AVATAR_NOT_UPLOADED, ex.getStatus());
    }

    @Test
    void confirmShouldUpdateAvatarAndRemovePrevious() {
        StatObjectResponse stat = mock(StatObjectResponse.class);
        when(stat.size()).thenReturn(2048L);
        when(stat.contentType()).thenReturn("image/jpeg");
        when(minioUtil.statObject("avatar/1/new.jpg")).thenReturn(stat);
        when(minioUtil.deleteFile("avatar/1/old.jpg")).thenReturn(true);
        when(userInfoService.getUserBriefDtoById(1L))
                .thenReturn(UserBriefDto.builder().id(1L).avatar("avatar/1/old.jpg").build());

        String path = service.confirm(1L, "avatar/1/new.jpg");

        assertEquals("avatar/1/new.jpg", path);
        ArgumentCaptor<UpdateUserInfoDto> captor = ArgumentCaptor.forClass(UpdateUserInfoDto.class);
        verify(userInfoService).updateUser(captor.capture());
        assertEquals(1L, captor.getValue().getId());
        assertEquals("avatar/1/new.jpg", captor.getValue().getAvatar());
        verify(minioUtil).deleteFile("avatar/1/old.jpg");
    }

    @Test
    void confirmShouldKeepLegacyAvatar() {
        StatObjectResponse stat = mock(StatObjectResponse.class);
        when(stat.size()).thenReturn(2048L);
        when(stat.contentType()).thenReturn("image/jpeg");
        when(minioUtil.statObject("avatar/1/new.jpg")).thenReturn(stat);
        when(userInfoService.getUserBriefDtoById(1L))
                .thenReturn(UserBriefDto.builder().id(1L).avatar("legacy-uuid.jpg").build());

        service.confirm(1L, "avatar/1/new.jpg");

        // 历史头像不在本用户前缀下，不删除
        verify(minioUtil, never()).deleteFile("legacy-uuid.jpg");
    }

    @Test
    void confirmShouldDeleteObjectWhenSizeInvalid() {
        StatObjectResponse stat = mock(StatObjectResponse.class);
        when(stat.size()).thenReturn(5L * 1024 * 1024);
        when(stat.contentType()).thenReturn("image/jpeg");
        when(minioUtil.statObject("avatar/1/big.jpg")).thenReturn(stat);

        BusinessException ex = assertThrows(BusinessException.class,
                () -> service.confirm(1L, "avatar/1/big.jpg"));

        assertEquals(UserApiStatus.AVATAR_SIZE_TOO_LARGE, ex.getStatus());
        verify(minioUtil).deleteFile("avatar/1/big.jpg");
        verify(userInfoService, never()).updateUser(any());
    }

    private AvatarPresignDto image(String name, long size) {
        AvatarPresignDto dto = new AvatarPresignDto();
        dto.setContentType(name.endsWith(".png") ? "image/png" : "image/jpeg");
        dto.setSize(size);
        return dto;
    }
}