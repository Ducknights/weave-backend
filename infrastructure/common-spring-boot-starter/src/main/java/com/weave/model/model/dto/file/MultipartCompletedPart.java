package com.weave.model.model.dto.file;

/**
 * 已上传分片的分片号与 ETag（浏览器直传后收集）。
 */
public record MultipartCompletedPart(int partNumber, String etag) {
}
