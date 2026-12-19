package com.weave.ws.config;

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
 * 只有真正持有长连接的进程才应该绑定这条匿名队列 —— 所以它跟着连接层一起搬到了 ws-service：
 * 如果留在业务服务里，那条队列会一直堆积没人消费的消息。
 * <p>
 * 交换机本身仍由 rabbitmq starter 声明（{@code pushExchange}），这里只用 {@link Qualifier} 引用，避免重复声明。
 */
@Configuration
public class PushQueueConfig {

    /**
     * 每个 ws-service 实例一条匿名队列，绑定到 push.exchange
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