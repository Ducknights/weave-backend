package com.weave.notification.config;

import org.springframework.amqp.core.AcknowledgeMode;
import org.springframework.amqp.rabbit.config.SimpleRabbitListenerContainerFactory;
import org.springframework.amqp.rabbit.connection.ConnectionFactory;
import org.springframework.amqp.support.converter.MessageConverter;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * 通知落库消费者专用的监听容器工厂。
 * <p>
 * 为什么不复用 starter 里的默认工厂：通知落库必须"处理成功才确认"，
 * 失败要进死信队列而不是无限重投，所以这里显式用 {@link AcknowledgeMode#MANUAL}；
 * 私信/通知的<b>推送</b>消费者则用默认工厂（AUTO），推失败直接丢弃。
 * <p>
 * 背景：starter 自定义了名为 rabbitListenerContainerFactory 的工厂，Boot 的
 * {@code spring.rabbitmq.listener.simple.*} 配置不会应用到这个自定义工厂上，
 * 因此这里的 ack 模式必须显式设置，不能指望 yml。
 */
@Configuration
public class RabbitListenerConfig {

    /** 供 @RabbitListener(containerFactory = ...) 引用 */
    public static final String NOTIFICATION_CONTAINER_FACTORY = "notificationContainerFactory";

    @Bean
    public SimpleRabbitListenerContainerFactory notificationContainerFactory(ConnectionFactory connectionFactory,
                                                                            MessageConverter jsonMessageConverter) {
        SimpleRabbitListenerContainerFactory factory = new SimpleRabbitListenerContainerFactory();
        factory.setConnectionFactory(connectionFactory);
        factory.setMessageConverter(jsonMessageConverter);
        factory.setAcknowledgeMode(AcknowledgeMode.MANUAL);
        factory.setPrefetchCount(10);
        factory.setConcurrentConsumers(2);
        factory.setMaxConcurrentConsumers(4);
        return factory;
    }
}