package com.weave.recommend.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.List;

/**
 * 推荐服务可调参数，统一由 application.yml 的 recommend.* 绑定
 * <p>字段默认值与 yml 保持一致，方便本地不配也能跑
 */
@Data
@Component
@ConfigurationProperties(prefix = "recommend")
public class RecommendProperties {

    private Hot hot = new Hot();
    private Cf cf = new Cf();

    /**
     * 热门榜单参数
     */
    @Data
    public static class Hot {
        /** 时间窗口阶梯（天），依次尝试直到命中数据 */
        private List<Integer> windowDays = List.of(7, 30, 90);
        /** 榜单缓存条数 */
        private int topN = 500;
        /** 榜单缓存有效期 */
        private Duration cacheTtl = Duration.ofSeconds(120);
        /** 单次请求允许的最大条数 */
        private int maxLimit = 200;
    }

    /**
     * 协同过滤参数
     */
    @Data
    public static class Cf {
        /** 取用户最近的多少篇交互帖子 */
        private int recentPostLimit = 5;
        /** 每篇帖子保留的相似帖子数量 */
        private int topSimilarPosts = 20;
        /** 相似度计算的时间窗口（天） */
        private int daysToConsider = 30;
        /** 相似帖子缓存有效期（每日重算，多留几天兜底） */
        private Duration similarTtl = Duration.ofDays(3);
    }
}
