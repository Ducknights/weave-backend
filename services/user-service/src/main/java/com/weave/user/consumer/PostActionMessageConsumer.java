package com.weave.user.consumer;

import com.weave.redis.util.RedisUtil;
import com.weave.user.model.constant.CacheSpec;
import com.weave.user.model.dto.ActionDto;
import com.weave.user.model.eunms.ActionType;
import lombok.AllArgsConstructor;
import lombok.extern.log4j.Log4j2;
import com.weave.redis.constant.CacheKey;
import com.weave.rabbitmq.constant.MQueue;
import com.weave.model.constant.PostOperation;
import com.weave.model.model.dto.PostActionMessageDto;
import com.weave.user.service.ActionService;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.Set;

@Component
@AllArgsConstructor
@Log4j2
public class PostActionMessageConsumer {

    private final ActionService actionService;

    /** 操作类型 → ActionType + 缓存Key 联合映射 */
    private static final Map<String, ActionType> ACTION_TYPE_MAP = Map.of(
            PostOperation.LIKE, ActionType.LIKE,
            PostOperation.COLLECT, ActionType.COLLECT,
            PostOperation.VIEW, ActionType.VIEW,
            PostOperation.UNLIKE, ActionType.LIKE,
            PostOperation.UNCOLLECT, ActionType.COLLECT,
            PostOperation.DELETE_VIEW, ActionType.VIEW
    );

    /** 需要执行删除的操作 */
    private static final Set<String> DELETE_ACTIONS = Set.of(
            PostOperation.UNLIKE,
            PostOperation.UNCOLLECT,
            PostOperation.DELETE_VIEW
    );

    /** 监听帖子操作队列 */
    @RabbitListener(queues = MQueue.POST_ACTION_QUEUE_3)
    public void handlePostAction(PostActionMessageDto message) {
        log.info("收到消息: {}", message);
        String action = message.getAction();
        ActionType type = ACTION_TYPE_MAP.get(action);

        if (type == null) {
            log.warn("未知的操作类型: {}", action);
            return;
        }
        // 构建记录
        ActionDto actionDto = ActionDto.builder()
                .userId(message.getUserId())
                .targetId(message.getPostId())
                .type(type)
                .build();
        // 如果是删除操作
        if (DELETE_ACTIONS.contains(action)) {
            actionService.deleteRecord(actionDto);
        }
        // 否则执行添加操作
        else {
            actionService.addRecord(actionDto);
        }
    }
}