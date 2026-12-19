package com.weave.rabbitmq.push;

import com.weave.model.model.dto.PushTaskDto;
import com.weave.model.util.AfterCommit;
import com.weave.rabbitmq.util.MQUtil;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * 推送的生产侧入口 —— 业务域要推实时事件，只调这里。
 * <p>
 * 事务内调用会自动延后到提交之后，避免出现"推了但查不到"。
 */
@Component
@RequiredArgsConstructor
public class PushGateway {

    private final MQUtil mqUtil;

    /**
     * 广播一条推送事件
     *
     * @param userId  接收者
     * @param event   事件名，见 {@link com.weave.model.constant.PushEvent}
     * @param payload 载荷
     */
    public void push(Long userId, String event, Object payload) {
        if (userId == null || event == null) {
            return;
        }
        AfterCommit.run(() -> mqUtil.push(PushTaskDto.builder()
                .userId(userId)
                .event(event)
                .payload(payload)
                .build()));
    }
}
