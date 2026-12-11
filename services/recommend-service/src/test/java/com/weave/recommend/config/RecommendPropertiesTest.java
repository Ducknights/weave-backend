package com.weave.recommend.config;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.ConfigurationPropertySources;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.env.MutablePropertySources;
import org.springframework.core.env.PropertySource;
import org.springframework.core.io.ClassPathResource;

import java.time.Duration;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 校验 application.yml 中的 recommend.* 能被正确绑定（键名写错会静默用默认值，这里兜住）
 */
class RecommendPropertiesTest {

    @Test
    @DisplayName("application.yml 的 recommend.* 能绑定到 RecommendProperties")
    void bindFromYml() throws Exception {
        YamlPropertySourceLoader loader = new YamlPropertySourceLoader();
        List<PropertySource<?>> sources = loader.load("application", new ClassPathResource("application.yml"));

        MutablePropertySources propertySources = new MutablePropertySources();
        sources.forEach(propertySources::addLast);
        Binder binder = new Binder(ConfigurationPropertySources.from(propertySources));

        RecommendProperties properties = binder.bind("recommend", Bindable.of(RecommendProperties.class)).get();

        assertThat(properties.getHot().getWindowDays()).containsExactly(7, 30, 90);
        assertThat(properties.getHot().getTopN()).isEqualTo(500);
        assertThat(properties.getHot().getCacheTtl()).isEqualTo(Duration.ofSeconds(120));
        assertThat(properties.getHot().getMaxLimit()).isEqualTo(200);
        assertThat(properties.getCf().getRecentPostLimit()).isEqualTo(5);
        assertThat(properties.getCf().getTopSimilarPosts()).isEqualTo(20);
        assertThat(properties.getCf().getDaysToConsider()).isEqualTo(30);
        assertThat(properties.getCf().getSimilarTtl()).isEqualTo(Duration.ofDays(3));
    }
}
