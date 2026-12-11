package com.weave.draft.service.impl;

import com.weave.draft.config.DirectUploadProperties;
import com.weave.draft.exception.BusinessException;
import com.weave.draft.mapper.DraftUploadRecordMapper;
import com.weave.draft.model.entity.DraftUploadRecord;
import com.weave.draft.model.enums.DraftApiStatus;
import com.weave.draft.model.vo.FileObjectInfo;
import com.weave.draft.model.vo.PresignFileVo;
import com.weave.draft.service.DraftUploadPolicy;
import com.weave.minio.util.MinioUtil;
import io.minio.StatObjectResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class DraftUploadServiceImplTest {

    private MinioUtil minioUtil;
    private DraftUploadRecordMapper uploadRecordMapper;
    private DraftUploadServiceImpl service;

    @BeforeEach
    void setUp() {
        minioUtil = mock(MinioUtil.class);
        uploadRecordMapper = mock(DraftUploadRecordMapper.class);
        when(minioUtil.presignPut(anyString(), anyString(), anyInt()))
                .thenReturn("http://localhost:9000/upload");
        DirectUploadProperties properties = new DirectUploadProperties();
        service = new DraftUploadServiceImpl(
                minioUtil, properties, uploadRecordMapper, new DraftUploadPolicy(properties));
    }

    @Test
    void presignShouldGenerateOwnedKeyAndRecord() {
        List<PresignFileVo> result = service.presign(1001L, List.of("image/jpeg"));

        assertEquals(1, result.size());
        PresignFileVo vo = result.get(0);
        assertTrue(vo.getObjectName().startsWith("res/1001/"));
        assertTrue(vo.getObjectName().endsWith(".jpg"));
        assertEquals("image/jpeg", vo.getHeaders().get("Content-Type"));
        assertEquals("http://localhost:9000/upload", vo.getUploadUrl());

        ArgumentCaptor<DraftUploadRecord> captor = ArgumentCaptor.forClass(DraftUploadRecord.class);
        verify(uploadRecordMapper).insert(captor.capture());
        assertEquals("PENDING", captor.getValue().getStatus());
        assertEquals(1001L, captor.getValue().getUserId());
    }

    @Test
    void presignShouldRejectUnsupportedType() {
        BusinessException ex = assertThrows(BusinessException.class,
                () -> service.presign(1L, List.of("application/pdf")));
        assertEquals(DraftApiStatus.INVALID_FILE_TYPE, ex.getStatus());
    }

    @Test
    void presignShouldValidateAllTypesBeforeInserting() {
        BusinessException ex = assertThrows(BusinessException.class,
                () -> service.presign(1L, List.of("image/jpeg", "application/pdf")));
        assertEquals(DraftApiStatus.INVALID_FILE_TYPE, ex.getStatus());

        verifyNoInteractions(uploadRecordMapper);
        verify(minioUtil, never()).presignPut(anyString(), anyString(), anyInt());
    }

    @Test
    void validateResourcesShouldRejectOversizeObject() {
        StatObjectResponse stat = mock(StatObjectResponse.class);
        when(stat.size()).thenReturn(11L * 1024 * 1024);
        when(stat.contentType()).thenReturn("image/jpeg");
        when(minioUtil.statObject("res/1/202609/a.jpg")).thenReturn(stat);

        BusinessException ex = assertThrows(BusinessException.class,
                () -> service.validateResources(1L, List.of("res/1/202609/a.jpg")));

        assertEquals(DraftApiStatus.FILE_TOO_LARGE, ex.getStatus());
        verify(minioUtil).deleteFile("res/1/202609/a.jpg");
    }

    @Test
    void validateResourcesShouldRejectAnotherUsersKey() {
        BusinessException ex = assertThrows(BusinessException.class,
                () -> service.validateResources(2L, List.of("res/1/202609/a.jpg")));
        assertEquals(DraftApiStatus.FILE_ACCESS_DENIED, ex.getStatus());
    }

    @Test
    void validateResourcesShouldRejectMissingObject() {
        when(minioUtil.statObject("res/1/202609/a.jpg")).thenReturn(null);

        BusinessException ex = assertThrows(BusinessException.class,
                () -> service.validateResources(1L, List.of("res/1/202609/a.jpg")));
        assertEquals(DraftApiStatus.FILE_NOT_FOUND, ex.getStatus());
    }

    @Test
    void validateResourcesShouldReturnMetadataForValidObject() {
        StatObjectResponse stat = mock(StatObjectResponse.class);
        when(stat.size()).thenReturn(2048L);
        when(stat.contentType()).thenReturn("image/jpeg");
        when(minioUtil.statObject("res/1/202609/a.jpg")).thenReturn(stat);

        Map<String, FileObjectInfo> result =
                service.validateResources(1L, List.of("res/1/202609/a.jpg"));

        assertEquals(1, result.size());
        assertEquals(2048L, result.get("res/1/202609/a.jpg").size());
        assertEquals("image/jpeg", result.get("res/1/202609/a.jpg").contentType());
    }

    @Test
    void validateResourcesShouldRejectNonManagedKey() {
        BusinessException ex = assertThrows(BusinessException.class,
                () -> service.validateResources(1L, List.of("legacy-uuid.jpg")));

        assertEquals(DraftApiStatus.FILE_ACCESS_DENIED, ex.getStatus());
    }

    @Test
    void markReferencedShouldUpdateExistingRecord() {
        FileObjectInfo info = new FileObjectInfo("res/1/202609/a.jpg", 1024L, "image/jpeg");
        when(uploadRecordMapper.markReferenced("res/1/202609/a.jpg", 1L)).thenReturn(1);

        service.markReferenced(1L, List.of("res/1/202609/a.jpg"), Map.of("res/1/202609/a.jpg", info));

        verify(uploadRecordMapper).markReferenced(eq("res/1/202609/a.jpg"), eq(1L));
    }
}
