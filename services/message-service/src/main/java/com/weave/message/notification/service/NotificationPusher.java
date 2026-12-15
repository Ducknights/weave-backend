package com.weave.message.notification.service;

import com.weave.message.notification.model.dto.NotificationPushDto;
import com.weave.message.notification.model.vo.UnreadCountVo;
import com.weave.message.push.PushEvent;
import com.weave.model.model.dto.PushTaskDto;
import com.weave.rabbitmq.util.MQUtil;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * 通知推送的广播入口。
 * <p>
 * 把"落库结果 → 推送任务"的映射收在一处，避免每个触发方各写一份。
 * <p>
 * 为什么拆成两条任务（内容 + 红点）而不是塞进一个 payload：
 * 推送层只认"用户 + 事件名 + 载荷"，让它去拆 {@code {notification, unread}} 这种组合结构，
 * 等于把通知域的语义漏进共享层。拆开之后推送层完全无状态、无领域知识。
 */
@Component
@RequiredArgsConstructor
public class NotificationPusher {

    private final MQUtil mqUtil;

    /**
     * 新通知落库后：推内容 + 更新红点
     */
    public void push(NotificationPushDto pushed) {
        if (pushed == null || pushed.getUserId() == null) {
            return;
        }
        if (pushed.getNotification() != null) {
            mqUtil.push(PushTaskDto.builder()
                    .userId(pushed.getUserId())
                    .event(PushEvent.NOTIFICATION_PUSH)
                    .payload(pushed.getNotification())
                    .build());
        }
        pushUnread(pushed.getUserId(), pushed.getUnreadCount());
    }

    /**
     * 只播红点（已读回执、清扫之后用，不重复推列表项）
     */
    public void pushUnread(Long userId, UnreadCountVo unread) {
        if (userId == null || unread == null) {
            return;
        }
        mqUtil.push(PushTaskDto.builder()
                .userId(userId)
                .event(PushEvent.NOTIFICATION_UNREAD)
                .payload(unread)
                .build());
    }
}