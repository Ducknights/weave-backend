package com.weave.model.model.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/**
 * 草稿审核通过后发布消息
 * 合并后为进程内调用参数（原 draft-service -> post-service 的 MQ 消息体）
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class DraftPublishMessageDto {
    /** 草稿ID（用于幂等/追踪） */
    private Long draftId;
    /** 作者用户ID */
    private Long userId;
    /** 社团ID */
    private Long clubId;
    /** 标题 */
    private String title;
    /** 内容 */
    private String content;
    /** 资源（封面图等）路径列表 */
    private List<String> resources;
}
