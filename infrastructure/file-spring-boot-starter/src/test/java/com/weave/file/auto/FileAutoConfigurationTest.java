package com.weave.file.auto;

import com.weave.file.service.FileService;
import com.weave.minio.util.MinioUtil;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

class FileAutoConfigurationTest {

    private final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(FileAutoConfiguration.class))
            .withBean(MinioUtil.class, () -> mock(MinioUtil.class));

    @Test
    void shouldCreateFileServiceWhenMinioUtilPresent() {
        contextRunner.run(context ->
                assertThat(context).hasSingleBean(FileService.class));
    }

    @Test
    void shouldNotCreateFileServiceWhenDisabled() {
        contextRunner
                .withPropertyValues("file.service.enabled=false")
                .run(context -> assertThat(context).doesNotHaveBean(FileService.class));
    }

    @Test
    void shouldNotCreateFileServiceWithoutMinioUtil() {
        new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(FileAutoConfiguration.class))
                .run(context -> assertThat(context).doesNotHaveBean(FileService.class));
    }
}
