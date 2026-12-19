package com.weave.im.model.dto;

import lombok.Data;

/**
 * 发送消息请求体（HTTP 上行，v2 起替代 socket 的 {@code message:send}）。
 * <p>
 * 这里<b>故意没有 fromId</b>：发送者一律取自网关鉴权后的用户身份。
 * 客户端能填发送者的字段迟早会被当成可信输入。
 */
@Data
public class SendMessageDTO {
    // 接收者ID
    private Long toId;
    // 消息内容
    private String content;
}
