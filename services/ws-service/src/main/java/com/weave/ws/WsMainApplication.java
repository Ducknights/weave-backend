package com.weave.ws;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * 推送网关。
 * <p>
 * 只做三件事：<b>接连接</b>、<b>收推送任务</b>、<b>推本地连接</b>。
 */
@SpringBootApplication
public class WsMainApplication {
    public static void main(String[] args) {
        SpringApplication.run(WsMainApplication.class, args);
    }
}
