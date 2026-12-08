package com.weave.post;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.cloud.client.discovery.EnableDiscoveryClient;
import org.springframework.cloud.openfeign.EnableFeignClients;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * 内容服务启动类。
 * <p>
 * 合并了原 draft-service（投稿/审核）与 post-service（已发布内容），两者共用单库 {@code weave-post}：
 * 审核通过后的发布动作在本进程内完成，不再经由 RabbitMQ 往返。
 * <p>
 * 注意两处必须显式声明：
 * <ul>
 *   <li>{@code scanBasePackages}：草稿相关 Bean/MyBatis Mapper 在 {@code com.weave.draft} 包下，
 *       不写会静默不注册；</li>
 *   <li>{@code @EnableScheduling}：直传孤儿文件清理任务依赖它，漏写不会报错、只是永远不执行。</li>
 * </ul>
 */
@SpringBootApplication(scanBasePackages = {"com.weave.post", "com.weave.draft"})
@EnableDiscoveryClient
@EnableFeignClients(basePackages = {"com.weave.post", "com.weave.draft"})
@EnableScheduling
public class PostMainApplication {
    public static void main(String[] args) {
        SpringApplication.run(PostMainApplication.class, args);
    }
}
