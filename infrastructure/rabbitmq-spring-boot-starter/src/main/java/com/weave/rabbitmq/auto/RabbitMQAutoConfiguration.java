package com.weave.rabbitmq.auto;

import com.weave.rabbitmq.config.RabbitMQConfig;
import com.weave.rabbitmq.push.PushGateway;
import com.weave.rabbitmq.util.MQUtil;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;

@Configuration
@ConditionalOnProperty(prefix = "rabbitmq.auto", name = "enabled", havingValue = "true", matchIfMissing = true)
@Import({RabbitMQConfig.class, MQUtil.class, PushGateway.class})
public class RabbitMQAutoConfiguration {
}
