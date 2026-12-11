package com.weave.recommend.service;

import java.util.List;

public interface RecommendService {
    List<Long> recommend(Long userId, int limit);
    void computePostSimilarity();
    /** 刷新热门榜单缓存（定时任务调用） */
    void refreshHotPosts();
}
