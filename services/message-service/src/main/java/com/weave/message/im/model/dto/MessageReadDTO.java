package com.weave.message.im.model.dto;

import lombok.Data;

/**
 * 客户端上报的已读位置
 */
@Data
public class MessageReadDTO {
    // 会话ID
    private Long conversationId;
    // 已读到的消息ID
    private Long messageId;
}
