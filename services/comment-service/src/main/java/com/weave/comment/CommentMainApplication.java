package com.weave.comment;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.cloud.openfeign.EnableFeignClients;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@EnableFeignClients
// @EnableScheduling：布隆过滤器定时对账（BloomSyncJob#reconcile）依赖它，漏写不会报错、只是永远不执行
@EnableScheduling
public class CommentMainApplication {
    public static void main(String[] args) {
        SpringApplication.run(CommentMainApplication.class, args);
    }
}
