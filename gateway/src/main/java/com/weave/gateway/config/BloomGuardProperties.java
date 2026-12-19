package com.weave.gateway.config;

import com.weave.redis.bloom.BloomResource;
import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Configuration;

import java.util.ArrayList;
import java.util.List;

/**
 * 网关侧布隆守护规则。
 * <p>
 * 路径不再用正则硬编码，而是用 Spring 自己的 {@code PathPattern} 语法声明，
 * 与路由表同源；ID 长什么样由 {@link BloomResource} 决定，因此
 * {@code /api/post/hot} 这类静态段会被形状校验自动放行，不需要维护排除名单。
 */
@Data
@Configuration
@ConfigurationProperties(prefix = "weave.bloom.guard")
public class BloomGuardProperties {

    /** 守护模式 */
    private Mode mode = Mode.OFF;

    /** 守护规则，按声明顺序匹配，第一条命中的生效 */
    private List<Rule> rules = new ArrayList<>();

    public enum Mode {
        /** 关闭：不做任何判断 */
        OFF,
        /** 影子：只记录日志，不拦截 —— 可以用来验证 */
        SHADOW,
        /** 强制：判定不存在直接返回 404 */
        ENFORCE
    }

    @Data
    public static class Rule {
        /** 该路径下的 ID 属于哪种资源 */
        private BloomResource resource;
        /** PathPattern 语法，用 {id} 占位，例如 /api/post/{id} */
        private String pattern;
    }
}
