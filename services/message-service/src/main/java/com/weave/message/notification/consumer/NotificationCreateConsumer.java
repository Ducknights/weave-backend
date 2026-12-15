package com.weave.message.notification.consumer;

import com.rabbitmq.client.Channel;
import com.weave.message.config.RabbitListenerConfig;
import com.weave.message.notification.model.dto.NotificationPushDto;
import com.weave.message.notification.service.NotificationPusher;
import com.weave.message.notification.service.NotificationService;
import com.weave.model.model.dto.NotificationMessageDto;
import com.weave.rabbitmq.constant.MQueue;
import lombok.RequiredArgsConstructor;
import lombok.extern.log4j.Log4j2;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.amqp.support.AmqpHeaders;
import org.springframework.messaging.handler.annotation.Header;
import org.springframework.stereotype.Component;

import java.io.IOException;

/**
 * 通知落库消费者 —— 通知的<b>唯一</b>入库入口。
 * <p>
 * 队列是"单点消费"（一条持久队列，多实例竞争）：一条消息只会被一个实例处理，
 * 保证不会因为多实例而重复落库。落库成功后再广播到 push.exchange，
 * 由各实例分别推给自己持有的连接。
 */
@Log4j2
@Component
@RequiredArgsConstructor
public class NotificationCreateConsumer {

    private final NotificationService notificationService;
    private final NotificationPusher notificationPusher;

    @RabbitListener(queues = MQueue.NOTIFICATION_CREATE_QUEUE,
            containerFactory = RabbitListenerConfig.NOTIFICATION_CONTAINER_FACTORY)
    public void onCreate(NotificationMessageDto message, Channel channel,
                         @Header(AmqpHeaders.DELIVERY_TAG) long deliveryTag) throws IOException {
        try {
            NotificationPushDto pushed = notificationService.create(message);
            notificationPusher.push(pushed);
            channel.basicAck(deliveryTag, false);
        } catch (Exception e) {
            // 重试多半也没用（数据不合法等），直接进死信，避免无限重投
            log.error("通知落库失败，消息转入死信: {}", message, e);
            channel.basicNack(deliveryTag, false, false);
        }
    }
}