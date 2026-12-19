package com.weave.model.model.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 推送任务 —— 一条"把某个事件推给某个用户"的广播消息。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class PushTaskDto {

    /** 接收者 （谁）*/
    private Long userId;

    /** 事件名（什么通知）*/
    private String event;

    /** 事件载荷（什么内容） */
    private Object payload;
}
