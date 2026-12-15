package com.weave.message.notification.model.enums;

import com.weave.model.model.ApiStatus;
import lombok.Getter;
import lombok.RequiredArgsConstructor;

@Getter
@RequiredArgsConstructor
public enum NotificationApiStatus implements ApiStatus {

    LIST_SUCCESS(200, "获取通知列表成功"),
    UNREAD_COUNT_SUCCESS(200, "获取未读数成功"),
    READ_SUCCESS(200, "标记已读成功"),

    INVALID_TYPE(400, "通知类型不合法"),
    UNAUTHORIZED(401, "未授权"),

    INTERNAL_SERVER_ERROR(500, "服务器内部错误");

    private final int code;
    private final String msg;
}