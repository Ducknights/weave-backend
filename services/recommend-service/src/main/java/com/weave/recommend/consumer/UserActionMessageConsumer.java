package com.weave.recommend.consumer;

import com.rabbitmq.client.Channel;
import com.weave.recommend.config.RabbitListenerConfig;
import com.weave.recommend.service.ActionService;
import lombok.extern.slf4j.Slf4j;
import com.weave.rabbitmq.constant.MQueue;
import com.weave.model.constant.PostOperation;
import com.weave.model.model.dto.PostActionMessageDto;
import com.weave.recommend.model.dto.ActionDto;
import com.weave.recommend.model.enums.ActionEnum;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.amqp.support.AmqpHeaders;
import org.springframework.messaging.handler.annotation.Header;
import org.springframework.stereotype.Component;

import java.util.Map;

@Component
@Slf4j
public class UserActionMessageConsumer {

    private final ActionService actionService;

    public UserActionMessageConsumer(ActionService actionService) {
        this.actionService = actionService;
    }

    /** 操作类型 → 需要新增/刷新的行为类型 */
    private static final Map<String, ActionEnum> ACTION_TYPE_MAP = Map.of(
            PostOperation.LIKE, ActionEnum.LIKE,
            PostOperation.COLLECT, ActionEnum.COLLECT,
            PostOperation.VIEW, ActionEnum.VIEW
    );

    /** 操作类型 → 需要删除的行为类型（取消点赞只删 LIKE，不能把浏览记录一起删掉） */
    private static final Map<String, ActionEnum> DELETE_ACTION_TYPE_MAP = Map.of(
            PostOperation.UNLIKE, ActionEnum.LIKE,
            PostOperation.UNCOLLECT, ActionEnum.COLLECT,
            PostOperation.DELETE_VIEW, ActionEnum.VIEW
    );

    /**
     * 监听帖子操作队列
     * <p>容器是手动 ACK 模式，处理完必须显式 ack；失败则 nack 且不重回队列，由死信队列兜底，
     * 避免消息一直 unacked 卡住消费者。
     */
    @RabbitListener(queues = MQueue.POST_ACTION_QUEUE_2,
            containerFactory = RabbitListenerConfig.ACTION_CONTAINER_FACTORY)
    public void handlePostAction(PostActionMessageDto message,
                                 Channel channel,
                                 @Header(AmqpHeaders.DELIVERY_TAG) long deliveryTag) {
        if (message == null) {
            log.warn("收到空的行为消息，直接丢弃");
            ack(channel, deliveryTag);
            return;
        }

        String action = message.getAction();
        ActionEnum addType = ACTION_TYPE_MAP.get(action);
        ActionEnum deleteType = DELETE_ACTION_TYPE_MAP.get(action);

        // 未知操作类型属于脏消息，ack 掉避免反复重投
        if (addType == null && deleteType == null) {
            log.warn("未知的操作类型: {}", action);
            ack(channel, deliveryTag);
            return;
        }

        ActionDto actionDto = ActionDto.builder()
                .userId(message.getUserId())
                .postId(message.getPostId())
                .type(addType != null ? addType : deleteType)
                .build();

        try {
            if (addType != null) {
                actionService.addRecord(actionDto);
            } else {
                actionService.deleteRecord(actionDto);
            }
            ack(channel, deliveryTag);
        } catch (Exception e) {
            log.error("处理用户行为消息失败，转入死信队列: userId={}, postId={}, action={}",
                    message.getUserId(), message.getPostId(), action, e);
            nack(channel, deliveryTag);
        }
    }

    private void ack(Channel channel, long deliveryTag) {
        try {
            channel.basicAck(deliveryTag, false);
        } catch (Exception e) {
            log.warn("消息 ACK 失败: deliveryTag={}", deliveryTag, e);
        }
    }

    private void nack(Channel channel, long deliveryTag) {
        try {
            channel.basicNack(deliveryTag, false, false);
        } catch (Exception e) {
            log.warn("消息 NACK 失败: deliveryTag={}", deliveryTag, e);
        }
    }
}
