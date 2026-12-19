package com.weave.ws.push;

import com.weave.model.model.dto.PushTaskDto;
import lombok.RequiredArgsConstructor;
import lombok.extern.log4j.Log4j2;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;

/**
 * 推送消费者 —— 接住 {@code push.exchange} 的广播，推本实例连接。
 * <p>
 * 推送是尽力而为：失败只记日志，不重试（用户下次拉列表即可，无需离线队列）。
 */
@Log4j2
@Component
@RequiredArgsConstructor
public class PushConsumer {

    private final PushService pushService;

    @RabbitListener(queues = "#{pushQueue.name}")
    public void onPush(PushTaskDto task) {
        if (task == null || task.getUserId() == null || task.getEvent() == null) {
            return;
        }
        try {
            int sent = pushService.push(task.getUserId(), task.getEvent(), task.getPayload());
            if (sent == 0) {
                log.debug("用户 {} 不在本实例，跳过推送: event={}", task.getUserId(), task.getEvent());
            }
        } catch (Exception e) {
            log.error("推送失败: userId={}, event={}", task.getUserId(), task.getEvent(), e);
        }
    }
}