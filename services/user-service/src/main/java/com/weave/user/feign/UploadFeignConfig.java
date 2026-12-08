package com.weave.user.feign;

import com.weave.model.constant.Header;
import feign.RequestInterceptor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;

/**
 * upload-service 客户端的专用配置：补内部调用密钥头。
 * <p>
 * 不加 {@code @Configuration}，避免这个 Bean 扩散到全局 Feign 配置。
 */
public class UploadFeignConfig {

    @Bean
    public RequestInterceptor internalSecretInterceptor(
            @Value("${weave.internal.secret:}") String internalSecret) {
        return template -> {
            if (internalSecret != null && !internalSecret.isBlank()) {
                template.header(Header.X_INTERNAL_SECRET, internalSecret);
            }
        };
    }
}
