package com.weave.model.model.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class PostActionMessageDto {
    /**
     * 操作人用户ID（谁）
     */
    private Long userId;
    /**
     * 帖子ID（对哪个帖子）
     */
    private Long postId;
    /**
     * 动作（干了什么）
     */
    private String action;
    /**
     * 帖子作者ID（通知给谁）
     */
    private Long authorId;
}
