package com.weave.model.model.dto.file;

import java.util.Map;

/**
 * 一个文件的直传签名结果。
 *
 * @param objectName 服务端生成的对象 Key（前端不得自行指定）
 * @param uploadUrl  预签名 PUT URL
 * @param headers    浏览器必须原样带回的请求头（Content-Type 参与签名）
 * @param expiresIn  有效期（秒）
 */
public record FilePresignItem(String objectName, String uploadUrl,
                              Map<String, String> headers, int expiresIn) {
}
