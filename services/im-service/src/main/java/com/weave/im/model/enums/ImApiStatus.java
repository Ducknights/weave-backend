package com.weave.im.model.enums;

import lombok.Getter;
import com.weave.model.model.ApiStatus;
import lombok.RequiredArgsConstructor;

@Getter
@RequiredArgsConstructor
public enum ImApiStatus implements ApiStatus {

    GET_CONVERSATIONS_SUCCESS(200, "获取会话列表成功"),
    GET_MESSAGES_SUCCESS(200, "获取消息成功"),
    SEND_MESSAGE_SUCCESS(200, "发送消息成功"),
    READ_SUCCESS(200, "已读上报成功"),

    INVALID_PARAM(400, "参数不合法"),
    UNAUTHORIZED(401, "未授权"),
    FORBIDDEN(403, "禁止访问"),
    NOT_FOUND(404, "会话不存在"),

    INTERNAL_SERVER_ERROR(500, "服务器内部错误");

    private final int code;
    private final String msg;
}
