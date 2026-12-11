package com.weave.file.auto;

import com.weave.file.service.FileService;
import com.weave.file.service.impl.FileServiceImpl;
import com.weave.minio.auto.MinioAutoConfiguration;
import com.weave.minio.util.MinioUtil;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;

/**
 * 文件业务自动配置。
 * <p>
 * 仅在 MinIO 客户端已就绪时启用；不再依赖 Spring Web。
 */
@AutoConfiguration(after = MinioAutoConfiguration.class)
@ConditionalOnBean(MinioUtil.class)
@ConditionalOnProperty(prefix = "file.service", name = "enabled", havingValue = "true", matchIfMissing = true)
public class FileAutoConfiguration {

    @Bean
    @ConditionalOnMissingBean
    public FileService fileService(MinioUtil minioUtil) {
        return new FileServiceImpl(minioUtil);
    }
}
