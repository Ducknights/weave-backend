package com.weave.message.notification.model.vo;

import com.fasterxml.jackson.databind.annotation.JsonSerialize;
import com.fasterxml.jackson.databind.ser.std.ToStringSerializer;
import lombok.Builder;
import lombok.Getter;

import java.time.LocalDateTime;

/**
 * 通知列表项。长整型 ID 统一序列化成字符串，避免前端 JS 精度丢失（与 CursorPageDto 一致）。
 */
@Getter
@Builder
public class NotificationVo {

    @JsonSerialize(using = ToStringSerializer.class)
    private Long id;

    /** 通知类型名 */
    private String type;

    private String bizType;

    @JsonSerialize(using = ToStringSerializer.class)
    private Long bizId;

    @JsonSerialize(using = ToStringSerializer.class)
    private Long actorId;

    private String actorName;

    private String actorAvatar;

    /** 聚合人数 */
    private Integer actorCount;

    private String title;

    /** 渲染后的完整文案，前端直接展示 */
    private String content;

    /** 跳转用 JSON 串 */
    private String payload;

    /** true 已读 / false 未读 */
    private Boolean read;

    private LocalDateTime createTime;
}