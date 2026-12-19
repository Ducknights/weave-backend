package com.weave.notification.service;

import com.weave.notification.model.dto.NotificationPushDto;
import com.weave.notification.model.dto.NotificationPushTaskDto;
import com.weave.notification.model.vo.UnreadCountVo;
import com.weave.model.constant.PushEvent;
import com.weave.rabbitmq.push.PushGateway;
import com.weave.rabbitmq.constant.MQueue;
import lombok.RequiredArgsConstructor;
import lombok.extern.log4j.Log4j2;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.stereotype.Component;

/**
 * 通知域的推送适配器。
 * <p>
 * 与 {@link PushGateway} 的分工：本类懂通知域——一条通知要拆成"内容 + 红点"两条推送事件；
 * 通用层只认"用户 + 事件名 + 载荷"，不理解通知的结构。
 * <p>
 * 为什么拆成两条而不是塞进一个 payload：推送层只认"用户 + 事件名 + 载荷"，
 * 让它去拆 {@code {notification, unread}} 这种组合结构，等于把通知域的语义漏进共享层。
 * <p>
 * {@link #enqueue} 是另一回事：它投的是 {@code notification.push} 队列（域内二次处理，
 * 稍后再组装载荷），不是"推给用户"，所以不走 {@link PushGateway}。
 */
@Log4j2
@Component
@RequiredArgsConstructor
public class NotificationPusher {

    private final PushGateway pushGateway;
    private final RabbitTemplate rabbitTemplate;

    /**
     * 落库确认之后调用：投递一条待推送任务。
     * <p>
     * 异常在这里吞掉是有意的——通知已经落库，投递失败只丢这一次实时推送，
     * 用户下次拉列表仍能看到；若向上抛，消费方会把"已落库"的消息 nack 进死信，
     * 而那条消息一旦重放，聚合计数会平白再涨一次。
     */
    public void enqueue(Long notificationId) {
        if (notificationId == null) {
            return;
        }
        try {
            rabbitTemplate.convertAndSend(MQueue.NOTIFICATION_EXCHANGE, MQueue.NOTIFICATION_PUSH_ROUTING_KEY,
                    NotificationPushTaskDto.builder().notificationId(notificationId).build());
        } catch (Exception e) {
            log.error("投递通知推送任务失败: notificationId={}", notificationId, e);
        }
    }

    /**
     * 新通知载荷组装完成后：推内容 + 更新红点
     */
    public void push(NotificationPushDto pushed) {
        if (pushed == null || pushed.getUserId() == null) {
            return;
        }
        if (pushed.getNotification() != null) {
            pushGateway.push(pushed.getUserId(), PushEvent.NOTIFICATION_PUSH, pushed.getNotification());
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
        pushGateway.push(userId, PushEvent.NOTIFICATION_UNREAD, unread);
    }
}
