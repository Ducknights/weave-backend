package com.weave.file.model.dto;

import java.util.List;

/**
 * 批量申请文件读 URL 的请求体（前端 → file-service）。
 * <p>
 * 只在本服务使用：没有 Feign 调用方、内容服务/用户服务也不会构造它，
 * 所以放在 file-service 自己的 {@code model/dto} 下，不进 {@code common} 的跨服务契约包。
 * <p>
 * 只有 Key 列表：有效期是服务端固定策略，客户端无法指定（传了也会被忽略）。
 *
 * @param keys 对象 Key 列表；支持 {@code res/...}（帖子/草稿资源）与 {@code avatar/...}（头像）
 */
public record FileUrlBatchRequest(List<String> keys) {
}