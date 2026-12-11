package com.weave.upload.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * presign 配额配置，对应前缀 {@code weave.file.upload-quota}。
 * <p>
 * 直传后预签名 URL 本身就是能力凭证，所以配额放在签发侧集中控制，避免各业务服务各写一套。
 */
@Data
@Component
@ConfigurationProperties(prefix = "weave.file.upload-quota")
public class UploadQuotaProperties {

    /**
     * 是否启用配额计数；关闭后不做任何 Redis 访问
     */
    private boolean enabled = true;

    /**
     * 单用户每小时的预签名文件数上限（按文件数而非请求数计）
     */
    private int maxPresignPerHour = 300;
}
