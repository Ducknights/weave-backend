package com.weave.message.config;

import org.springframework.amqp.core.AnonymousQueue;
import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.FanoutExchange;
import org.springframework.amqp.core.Queue;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * 推送用的广播队列声明。
 * <p>
 * 私信与通知共用一条队列
 * <p>
 * 为什么放在本服务而不是 rabbitmq starter：匿名队列是<b>每个实例一份</b>的，
 * 如果声明在 starter 里，所有引用 starter 的服务都会各自绑定一条队列却没人消费，
 * 消息会在这些队列里堆积。只有真正持有长连接的 message-service 才需要绑定。
 * <p>
 * 交换机本身仍由 starter 声明（{@code pushExchange}），这里只用 {@link Qualifier} 引用，避免重复声明。
 */
@Configuration
public class PushQueueConfig {

    /**
     * 每个 message-service 实例一条匿名队列，绑定到 push.exchange
     */
    @Bean
    public Queue pushQueue() {
        return new AnonymousQueue();
    }

    @Bean
    public Binding pushBinding(@Qualifier("pushQueue") Queue pushQueue,
                               @Qualifier("pushExchange") FanoutExchange pushExchange) {
        return BindingBuilder.bind(pushQueue).to(pushExchange);
    }
}
