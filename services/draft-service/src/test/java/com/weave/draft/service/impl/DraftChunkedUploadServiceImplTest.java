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
import com.weave.draft.service.DraftUploadPolicy;
import com.weave.minio.util.MinioUtil;
import io.minio.StatObjectResponse;
import io.minio.messages.Part;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class DraftChunkedUploadServiceImplTest {

    private static final long MB = 1024L * 1024L;

    private MinioUtil minioUtil;
    private DraftUploadRecordMapper uploadRecordMapper;
    private DirectUploadProperties properties;
    private DraftChunkedUploadServiceImpl service;

    @BeforeEach
    void setUp() {
        minioUtil = mock(MinioUtil.class);
        uploadRecordMapper = mock(DraftUploadRecordMapper.class);
        properties = new DirectUploadProperties();
        service = new DraftChunkedUploadServiceImpl(
                minioUtil, properties, uploadRecordMapper, new DraftUploadPolicy(properties));
        when(minioUtil.createMultipartUpload(anyString(), anyString())).thenReturn("upload-id");
        when(minioUtil.presignUploadPart(anyString(), anyString(), anyInt(), anyInt()))
                .thenAnswer(invocation -> "http://localhost:9000/part/" + invocation.getArgument(2));
    }

    @Test
    void initShouldCreateMultipartUploadAndReturnPartPlan() {
        MultipartInitVo vo = service.init(1001L, video(60 * MB));

        assertTrue(vo.getObjectName().startsWith("res/1001/"));
        assertTrue(vo.getObjectName().endsWith(".mp4"));
        assertEquals("upload-id", vo.getUploadId());
        assertEquals(5 * MB, vo.getPartSize());
        assertEquals(12, vo.getPartCount());
        assertEquals(600, vo.getExpiresIn());

        ArgumentCaptor<DraftUploadRecord> captor = ArgumentCaptor.forClass(DraftUploadRecord.class);
        verify(uploadRecordMapper).insert(captor.capture());
        assertEquals("PENDING", captor.getValue().getStatus());
        assertEquals(60 * MB, captor.getValue().getFileSize());
    }

    @Test
    void initShouldEnlargePartSizeWhenTooManyParts() {
        properties.setMaxParts(5);

        MultipartInitVo vo = service.init(1L, video(60 * MB));

        // 60MB / 5 片 = 12MB，向上取整到 MiB 后每片 12MB，共 5 片
        assertEquals(12 * MB, vo.getPartSize());
        assertEquals(5, vo.getPartCount());
    }

    @Test
    void initShouldRejectSmallFile() {
        BusinessException ex = assertThrows(BusinessException.class,
                () -> service.init(1L, video(2 * MB)));
        assertEquals(DraftApiStatus.MULTIPART_NOT_REQUIRED, ex.getStatus());
    }

    @Test
    void initShouldRejectUnsupportedType() {
        MultipartInitDto dto = video(60 * MB);
        dto.setContentType("application/pdf");

        BusinessException ex = assertThrows(BusinessException.class,
                () -> service.init(1L, dto));
        assertEquals(DraftApiStatus.INVALID_FILE_TYPE, ex.getStatus());
    }

    @Test
    void initShouldRejectOversizeVideo() {
        BusinessException ex = assertThrows(BusinessException.class,
                () -> service.init(1L, video(201 * MB)));
        assertEquals(DraftApiStatus.FILE_TOO_LARGE, ex.getStatus());
    }

    @Test
    void signPartsShouldReturnUrlPerPart() {
        List<com.weave.draft.model.vo.MultipartPartVo> parts =
                service.signParts(1L, parts("res/1/202609/a.mp4", "upload-id", 1, 2, 3));

        assertEquals(3, parts.size());
        assertEquals(1, parts.get(0).getPartNumber());
        assertEquals("http://localhost:9000/part/1", parts.get(0).getUploadUrl());
        assertEquals("PUT", parts.get(0).getMethod());
    }

    @Test
    void signPartsShouldRejectAnotherUsersKey() {
        BusinessException ex = assertThrows(BusinessException.class,
                () -> service.signParts(2L, parts("res/1/202609/a.mp4", "upload-id", 1)));
        assertEquals(DraftApiStatus.FILE_ACCESS_DENIED, ex.getStatus());
    }

    @Test
    void signPartsShouldRejectTooManyParts() {
        Integer[] numbers = new Integer[10];
        for (int i = 0; i < numbers.length; i++) {
            numbers[i] = i + 1;
        }

        BusinessException ex = assertThrows(BusinessException.class,
                () -> service.signParts(1L, parts("res/1/202609/a.mp4", "upload-id", numbers)));
        assertEquals(DraftApiStatus.TOO_MANY_PARTS, ex.getStatus());
    }

    @Test
    void completeShouldSubmitQuotedEtagsAndValidateObject() {
        StatObjectResponse stat = mock(StatObjectResponse.class);
        when(stat.size()).thenReturn(60 * MB);
        when(stat.contentType()).thenReturn("video/mp4");
        when(minioUtil.statObject("res/1/202609/a.mp4")).thenReturn(stat);

        String objectName = service.complete(1L, complete("res/1/202609/a.mp4", "upload-id",
                part(1, "\"etag-1\""), part(2, "etag-2")));

        assertEquals("res/1/202609/a.mp4", objectName);

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<Part>> captor = ArgumentCaptor.forClass(List.class);
        verify(minioUtil).completeMultipartUpload(eq("res/1/202609/a.mp4"), eq("upload-id"), captor.capture());
        assertEquals(2, captor.getValue().size());
        // minio-java 的 Part.etag() 会剥掉双引号，所以带引号与不带引号的输入最终归一化为同一形式
        assertEquals("etag-1", captor.getValue().get(0).etag());
        assertEquals("etag-2", captor.getValue().get(1).etag());
    }

    @Test
    void completeShouldDeleteObjectWhenSizeInvalid() {
        StatObjectResponse stat = mock(StatObjectResponse.class);
        when(stat.size()).thenReturn(300 * MB);
        when(stat.contentType()).thenReturn("video/mp4");
        when(minioUtil.statObject("res/1/202609/a.mp4")).thenReturn(stat);

        BusinessException ex = assertThrows(BusinessException.class,
                () -> service.complete(1L, complete("res/1/202609/a.mp4", "upload-id", part(1, "etag-1"))));

        assertEquals(DraftApiStatus.FILE_TOO_LARGE, ex.getStatus());
        verify(minioUtil).deleteFile("res/1/202609/a.mp4");
        verify(uploadRecordMapper).deleteByObjectName("res/1/202609/a.mp4", 1L);
    }

    @Test
    void completeShouldMapMinioFailureToSessionInvalid() {
        doThrow(new RuntimeException("NoSuchUpload"))
                .when(minioUtil).completeMultipartUpload(anyString(), anyString(), anyList());

        BusinessException ex = assertThrows(BusinessException.class,
                () -> service.complete(1L, complete("res/1/202609/a.mp4", "upload-id", part(1, "etag-1"))));

        assertEquals(DraftApiStatus.MULTIPART_SESSION_INVALID, ex.getStatus());
        verify(minioUtil, never()).statObject(anyString());
    }

    @Test
    void completeShouldRejectAnotherUsersKey() {
        BusinessException ex = assertThrows(BusinessException.class,
                () -> service.complete(2L, complete("res/1/202609/a.mp4", "upload-id", part(1, "etag-1"))));
        assertEquals(DraftApiStatus.FILE_ACCESS_DENIED, ex.getStatus());
    }

    @Test
    void abortShouldReleaseUploadAndRecord() {
        MultipartAbortDto dto = new MultipartAbortDto();
        dto.setObjectName("res/1/202609/a.mp4");
        dto.setUploadId("upload-id");

        service.abort(1L, dto);

        verify(minioUtil).abortMultipartUpload("res/1/202609/a.mp4", "upload-id");
        verify(uploadRecordMapper).deleteByObjectName("res/1/202609/a.mp4", 1L);
    }

    private MultipartInitDto video(long size) {
        MultipartInitDto dto = new MultipartInitDto();
        dto.setContentType("video/mp4");
        dto.setSize(size);
        return dto;
    }

    private MultipartPartsDto parts(String objectName, String uploadId, Integer... numbers) {
        MultipartPartsDto dto = new MultipartPartsDto();
        dto.setObjectName(objectName);
        dto.setUploadId(uploadId);
        dto.setPartNumbers(List.of(numbers));
        return dto;
    }

    private MultipartCompleteDto complete(String objectName, String uploadId, MultipartPartDto... parts) {
        MultipartCompleteDto dto = new MultipartCompleteDto();
        dto.setObjectName(objectName);
        dto.setUploadId(uploadId);
        dto.setParts(List.of(parts));
        return dto;
    }

    private MultipartPartDto part(int number, String etag) {
        MultipartPartDto part = new MultipartPartDto();
        part.setPartNumber(number);
        part.setEtag(etag);
        return part;
    }
}