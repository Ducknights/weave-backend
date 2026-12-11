package com.weave.minio.auto;

import com.weave.minio.config.MinioConfig;
import com.weave.minio.util.MinioUtil;
import io.minio.MinioAsyncClient;
import io.minio.MinioClient;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.util.StringUtils;

@Configuration
@ConditionalOnClass({MinioClient.class, MinioConfig.class})
@EnableConfigurationProperties(MinioConfig.class)
public class MinioAutoConfiguration {

    @Bean
    @ConditionalOnMissingBean
    public MinioClient minioClient(MinioConfig minioConfig) {
        return MinioClient.builder()
                .endpoint(minioConfig.getEndpoint())
                .credentials(minioConfig.getAccessKey(), minioConfig.getSecretKey())
                .build();
    }

    /**
     * 分片上传只存在于异步客户端：8.6.0 的 {@link MinioClient} 没有公开
     * create/complete/abortMultipartUpload，这里单独建一个内网客户端给服务端调用。
     */
    @Bean
    @ConditionalOnMissingBean
    public MinioAsyncClient minioAsyncClient(MinioConfig minioConfig) {
        return MinioAsyncClient.builder()
                .endpoint(minioConfig.getEndpoint())
                .region(minioConfig.getRegion())
                .credentials(minioConfig.getAccessKey(), minioConfig.getSecretKey())
                .build();
    }

    @Bean
    @ConditionalOnMissingBean
    public MinioUtil minioUtil(MinioClient minioClient,
                               MinioAsyncClient minioAsyncClient,
                               MinioConfig minioConfig) {
        // 预签名 URL 会被浏览器直接访问，必须使用浏览器可达的地址；
        MinioClient presignClient = minioClient;
        String publicEndpoint = minioConfig.getPublicEndpoint();
        if (StringUtils.hasText(publicEndpoint) && !publicEndpoint.equals(minioConfig.getEndpoint())) {
            presignClient = MinioClient.builder()
                    .endpoint(publicEndpoint)
                    .credentials(minioConfig.getAccessKey(), minioConfig.getSecretKey())
                    .build();
        }
        return new MinioUtil(minioClient, presignClient, minioAsyncClient, minioConfig);
    }
}
