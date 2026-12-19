package com.weave.post.consumer;


import com.weave.model.constant.PostOperation;
import com.weave.model.model.dto.NotificationMessageDto;
import com.weave.model.constant.NotificationType;
import com.weave.model.model.dto.PostActionMessageDto;
import com.weave.post.model.entity.Post;
import com.weave.post.service.PostCommandService;
import com.weave.rabbitmq.constant.MQueue;
import com.weave.rabbitmq.util.MQUtil;
import lombok.RequiredArgsConstructor;
import lombok.extern.log4j.Log4j2;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;

@Component
@Log4j2
@RequiredArgsConstructor
public class PostActionMessageConsumer {

    private final PostCommandService postCommandService;
    private final MQUtil mqUtil;

    /**
     * 监听帖子行为消息，异步更新统计数据
     */
    @RabbitListener(queues = MQueue.POST_ACTION_QUEUE_1)
    public void handlePostAction(PostActionMessageDto message) {
        try {
            log.info("收到帖子行为消息: userId={}, postId={}, action={}",
                    message.getUserId(), message.getPostId(), message.getAction());
            // 更新帖子统计信息
            postCommandService.updateStats(message.getPostId(), message.getAction());
            // 评论通知帖主：评论数链路此前是断的（comment-service 从不发 post.action），
            // 本次由 comment-service 补齐生产者后，这里顺手把"评论了你的帖子"的通知发出去。
            if (PostOperation.COMMENT.equals(message.getAction())) {
                notifyPostAuthor(message);
            }
        } catch (Exception e) {
            log.error("处理帖子行为消息失败", e);
        }
    }

    /**
     * 给帖主发"评论了你的帖子"通知。
     * <p>
     * 消息里没有评论ID，所以 bizId 用 postId：同一帖子的多条评论会聚合为一条
     * （"张三 等 5 人评论了你的帖子"），这正是通知中心想要的形态，也避免刷屏。
     */
    private void notifyPostAuthor(PostActionMessageDto message) {
        Post post = postCommandService.getById(message.getPostId());
        if (post == null || post.getUserId() == null) {
            return;
        }
        mqUtil.sendNotification(NotificationMessageDto.builder()
                .toUserId(post.getUserId())
                .actorId(message.getUserId())
                .type(NotificationType.COMMENT)
                .bizType("POST")
                .bizId(message.getPostId())
                .payload("{\"postId\":" + message.getPostId() + "}")
                .build());
    }
}