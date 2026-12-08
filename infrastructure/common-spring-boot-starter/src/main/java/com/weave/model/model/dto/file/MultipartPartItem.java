package com.weave.model.model.dto.file;

/**
 * 单个分片的直传签名结果。
 *
 * @param partNumber 分片号（从 1 开始）
 * @param uploadUrl  预签名分片 URL
 * @param expiresIn  有效期（秒）
 */
public record MultipartPartItem(int partNumber, String uploadUrl, int expiresIn) {
}
