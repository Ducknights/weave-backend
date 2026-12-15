package com.weave.message.notification.consumer;

import com.weave.message.notification.model.dto.NotificationPushDto;
import com.weave.message.notification.model.enums.NotificationType;
import com.weave.message.notification.service.NotificationPusher;
import com.weave.message.notification.service.NotificationService;
import com.weave.model.constant.PostOperation;
import com.weave.model.model.dto.NotificationMessageDto;
import com.weave.model.model.dto.PostActionMessageDto;
import com.weave.rabbitmq.constant.MQueue;
import lombok.RequiredArgsConstructor;
import lombok.extern.log4j.Log4j2;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;

/**
 * 帖子互动通知消费者。
 * <p>
 * 复用已有的 {@code post.action} 消息：帖子行为本来就会扇出到三条队列
 * （计数 / 推荐 / 我的点赞），这里加第 4 条只做通知，互不干扰。
 * <p>
 * 关注 {@code authorId} 字段：它由 post-service 在点赞/收藏时填入，
 * 没有作者信息的消息（老版本或未扩展的调用方）直接跳过，不做反查，避免 N+1。
 */
@Log4j2
@Component
@RequiredArgsConstructor
public class PostActionNotificationConsumer {

    private final NotificationService notificationService;
    private final NotificationPusher notificationPusher;

    @RabbitListener(queues = MQueue.POST_ACTION_QUEUE_4)
    public void onPostAction(PostActionMessageDto message) {
        if (message == null || message.getAuthorId() == null || message.getPostId() == null) {
            return;
        }
        NotificationType type = resolveType(message.getAction());
        if (type == null) {
            return;
        }

        NotificationMessageDto dto = NotificationMessageDto.builder()
                .userId(message.getAuthorId())
                .actorId(message.getUserId())
                .type(type.name())
                .bizType("POST")
                .bizId(message.getPostId())
                .payload("{\"postId\":" + message.getPostId() + "}")
                .build();
        try {
            NotificationPushDto pushed = notificationService.create(dto);
            notificationPusher.push(pushed);
        } catch (Exception e) {
            // 通知是附属能力，失败不能影响计数/推荐链路
            log.error("生成帖子互动通知失败: postId={}, action={}", message.getPostId(), message.getAction(), e);
        }
    }

    private NotificationType resolveType(String action) {
        if (action == null) {
            return null;
        }
        return switch (action) {
            case PostOperation.LIKE -> NotificationType.LIKE;
            case PostOperation.COLLECT -> NotificationType.COLLECT;
            default -> null;  // 取消赞/取消收藏/浏览等不通知
        };
    }
}