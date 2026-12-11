package com.weave.upload;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.cloud.client.discovery.EnableDiscoveryClient;

/**
 * 上传服务启动类。
 * <p>
 * 定位：**只做冷路径的控制面**，不碰文件字节、不持有数据库。
 * <ul>
 *   <li>签发单次 PUT / 分片上传 URL，对象 Key 与允许类型/大小在这里唯一决定；</li>
 *   <li>presign 配额（按用户按小时计数）；</li>
 *   <li>不负责：上传登记表、孤儿清理、保存草稿时的校验、GET URL 签名——那些留在内容服务/用户服务。</li>
 * </ul>
 * 这样拆分后它挂了只会让「申请上传 URL」失败，不会影响已发布帖子的读取链路（读路径仍由各服务本地签名）。
 */
@SpringBootApplication
@EnableDiscoveryClient
public class UploadMainApplication {
    public static void main(String[] args) {
        SpringApplication.run(UploadMainApplication.class, args);
    }
}
