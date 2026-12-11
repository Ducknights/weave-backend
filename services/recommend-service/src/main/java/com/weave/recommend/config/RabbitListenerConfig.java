package com.weave.recommend.config;

import lombok.RequiredArgsConstructor;
import org.springframework.amqp.core.AcknowledgeMode;
import org.springframework.amqp.rabbit.config.SimpleRabbitListenerContainerFactory;
import org.springframework.amqp.rabbit.connection.ConnectionFactory;
import org.springframework.amqp.support.converter.MessageConverter;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * 行为队列专用的监听容器工厂
 * <p>starter 中共享的 rabbitListenerContainerFactory 是 AUTO 模式，且不会读取
 * spring.rabbitmq.listener.simple.* 配置（其他服务的监听器依赖它，不能直接改），
 * 所以这里单独声明一个 MANUAL 模式的工厂，只给 {@code UserActionMessageConsumer} 使用。
 */
@Configuration
@RequiredArgsConstructor
public class RabbitListenerConfig {

    /** 行为消费者使用的容器工厂 bean 名称 */
    public static final String ACTION_CONTAINER_FACTORY = "recommendActionListenerContainerFactory";

    private final ConnectionFactory connectionFactory;
    private final MessageConverter messageConverter;

    @Bean(ACTION_CONTAINER_FACTORY)
    public SimpleRabbitListenerContainerFactory recommendActionListenerContainerFactory() {
        SimpleRabbitListenerContainerFactory factory = new SimpleRabbitListenerContainerFactory();
        factory.setConnectionFactory(connectionFactory);
        factory.setMessageConverter(messageConverter);
        // 手动 ACK：由消费者显式 basicAck / basicNack
        factory.setAcknowledgeMode(AcknowledgeMode.MANUAL);
        // 处理失败直接拒绝、不重回队列，交给死信队列兜底
        factory.setDefaultRequeueRejected(false);
        factory.setConcurrentConsumers(3);
        factory.setMaxConcurrentConsumers(10);
        factory.setPrefetchCount(10);
        return factory;
    }
}
