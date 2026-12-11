package com.weave.minio.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "minio")
@Data
public class MinioConfig {
    
    /**
     * MinIO 访问地址（服务端内部操作用，如 stat/copy/remove）
     */
    private String endpoint;

    /**
     * 浏览器可访问的 MinIO 地址（用于生成预签名 URL）
     * <p>
     * 为空时复用 {@link #endpoint}。本地开发通常是 http://localhost:9000，
     * 生产环境应配置为独立子域（如 https://files.example.com），避免把内网地址写进预签名 URL。
     */
    private String publicEndpoint;

    /**
     * 存储区域（MinIO 默认 us-east-1）
     * <p>
     * 显式配置后，预签名不再请求 GetBucketLocation，避免依赖公网 endpoint 的服务端可达性。
     */
    private String region = "us-east-1";

    /**
     * 访问密钥
     */
    private String accessKey;

    /**
     * 秘密密钥
     */
    private String secretKey;

    /**
     * 默认存储桶
     */
    private String bucket;
}
