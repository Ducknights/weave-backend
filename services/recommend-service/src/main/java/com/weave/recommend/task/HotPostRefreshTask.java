package com.weave.recommend.task;

import com.weave.recommend.service.RecommendService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 热门榜单刷新任务
 * <p>把热门帖子ID列表算好写入 Redis，请求侧直接读缓存，
 * 避免每次请求都对 user_action 做一次全表聚合。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class HotPostRefreshTask {

    private final RecommendService recommendService;

    /** 刷新间隔由 recommend.hot.refresh-interval-ms 控制，默认 60s */
    @Scheduled(fixedDelayString = "${recommend.hot.refresh-interval-ms:60000}")
    public void refreshHotPosts() {
        try {
            recommendService.refreshHotPosts();
        } catch (Exception e) {
            log.error("定时任务：热门榜单刷新失败", e);
        }
    }
}
