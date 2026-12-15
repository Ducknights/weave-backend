package com.weave.message.notification.handler;

import com.corundumstudio.socketio.SocketIOClient;
import com.corundumstudio.socketio.annotation.OnEvent;
import com.weave.message.notification.model.dto.NotificationReadDTO;
import com.weave.message.notification.model.vo.UnreadCountVo;
import com.weave.message.notification.service.NotificationPusher;
import com.weave.message.notification.service.NotificationService;
import com.weave.message.push.PushEvent;
import lombok.RequiredArgsConstructor;
import lombok.extern.log4j.Log4j2;
import org.springframework.stereotype.Component;

/**
 * 通知域的 Socket 事件：客户端点开通知后上报已读。
 * <p>
 * 已读后把最新未读数广播出去，这样同一用户的其他端（可能在别的实例上）
 * 红点也能同步，而不是各自等下一次刷新。
 */
@Log4j2
@Component
@RequiredArgsConstructor
public class NotificationSocketHandler {

    private final NotificationService notificationService;
    private final NotificationPusher notificationPusher;

    @OnEvent(PushEvent.NOTIFICATION_READ)
    public void onNotificationRead(SocketIOClient client, NotificationReadDTO dto) {
        Long userId = client.get(PushEvent.USER_ID);
        if (userId == null || dto == null) {
            return;
        }
        try {
            notificationService.markRead(userId, dto.getIds(), dto.getType());
            UnreadCountVo unread = notificationService.unreadCount(userId);
            // 只广播红点，不重复推列表项
            notificationPusher.pushUnread(userId, unread);
            log.debug("通知已读: userId={}, ids={}, type={}", userId, dto.getIds(), dto.getType());
        } catch (Exception e) {
            log.error("处理通知已读失败: userId={}", userId, e);
        }
    }
}