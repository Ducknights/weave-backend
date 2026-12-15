package com.weave.message.notification.model.dto;

import com.weave.message.notification.model.vo.NotificationVo;
import com.weave.message.notification.model.vo.UnreadCountVo;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 通知推送载荷（仅 message-service 内部使用）。
 * <p>
 * 落库后广播到 fanout 交换机，每个实例收到后各自推给本地连接。
 * 同时带上最新的未读数，客户端不用为了更新红点再发一次 HTTP。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class NotificationPushDto {

    private NotificationVo notification;

    private UnreadCountVo unreadCount;

    /** 接收者 */
    private Long userId;
}