package com.weave.model.model.dto.file;

import java.util.List;

/**
 * 批量申请文件读 URL（前端 → file-service）。
 *
 * @param keys   对象 Key 列表；支持 {@code res/...}（帖子/草稿资源）与 {@code avatar/...}（头像）
 * @param expiry 有效期（秒），为空时用默认值；由服务端夹紧到 [MIN_EXPIRY, MAX_EXPIRY]
 */
public record FileUrlBatchRequest(List<String> keys, Integer expiry) {
}