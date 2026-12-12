package com.weave.model.model.dto.file;

import java.util.List;

/**
 * 批量申请文件读 URL（前端 → file-service）。
 * <p>
 * 只有 Key 列表：有效期是服务端固定策略，客户端无法指定（传了也会被忽略）。
 *
 * @param keys 对象 Key 列表；支持 {@code res/...}（帖子/草稿资源）与 {@code avatar/...}（头像）
 */
public record FileUrlBatchRequest(List<String> keys) {
}