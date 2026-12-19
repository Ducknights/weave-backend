package com.weave.notification.model.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 通知推送任务（仅 notification-service 内部转发）。
 * <p>
 * 只带通知主键：落库已经提交，推送侧按 id 回查当前状态再组装载荷。
 * 这样消息体小、可安全重试，也不会把领域 VO 固化进 MQ 消息。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class NotificationPushTaskDto {

    /** 已落库的通知 ID */
    private Long notificationId;
}
