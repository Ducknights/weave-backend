package com.weave.recommend.service.impl;

import com.fasterxml.jackson.core.type.TypeReference;
import com.weave.recommend.config.RecommendProperties;
import com.weave.recommend.mapper.UserActionMapper;
import com.weave.recommend.model.dto.PostWeightDto;
import com.weave.redis.constant.CacheKey;
import com.weave.redis.util.RedisUtil;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentMatchers;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * 热门榜单缓存相关逻辑的单元测试
 */
@ExtendWith(MockitoExtension.class)
class RecommendServiceImplTest {

    @Mock
    private UserActionMapper userActionMapper;

    @Mock
    private RedisUtil redisUtil;

    /** 使用默认可调参数（窗口 7/30/90、topN 500、maxLimit 200） */
    private final RecommendProperties properties = new RecommendProperties();

    private RecommendServiceImpl recommendService;

    @BeforeEach
    void setUp() {
        recommendService = new RecommendServiceImpl(userActionMapper, redisUtil, properties);
    }

    @Test
    @DisplayName("命中热门缓存时直接切片返回，不查询数据库")
    void recommendHitCache() {
        stubCache(List.of(1L, 2L, 3L));

        assertThat(recommendService.recommend(null, 2)).containsExactly(1L, 2L);
        verifyNoInteractions(userActionMapper);
    }

    @Test
    @DisplayName("缓存未命中时回源计算并回填缓存")
    void recommendMissCache() {
        stubCache(null);
        when(userActionMapper.selectHotPosts(any(), anyInt()))
                .thenReturn(List.of(postWeight(11L), postWeight(22L)));

        assertThat(recommendService.recommend(null, 10)).containsExactly(11L, 22L);
        verify(redisUtil).set(eq(CacheKey.HOT_POST_LIST), eq(List.of(11L, 22L)), any(), eq(false));
    }

    @Test
    @DisplayName("7天窗口无数据时按阶梯回退到下一个窗口")
    void recommendFallbackWindow() {
        stubCache(null);
        when(userActionMapper.selectHotPosts(any(), anyInt()))
                .thenReturn(List.of(), List.of(postWeight(33L)));

        assertThat(recommendService.recommend(null, 10)).containsExactly(33L);
        verify(userActionMapper, times(2)).selectHotPosts(any(), anyInt());
    }

    @Test
    @DisplayName("所有窗口都没有数据时回退到全量历史")
    void recommendFallbackAllTime() {
        stubCache(null);
        when(userActionMapper.selectHotPosts(any(), anyInt()))
                .thenReturn(List.of(), List.of(), List.of(), List.of(postWeight(44L)));

        assertThat(recommendService.recommend(null, 10)).containsExactly(44L);
        verify(userActionMapper).selectHotPosts(eq(null), anyInt());
    }

    @Test
    @DisplayName("没有任何行为数据时返回空列表且不写缓存")
    void recommendEmptyWhenNoData() {
        stubCache(null);
        when(userActionMapper.selectHotPosts(any(), anyInt())).thenReturn(List.of());

        assertThat(recommendService.recommend(null, 10)).isEmpty();
        verify(redisUtil, never()).set(anyString(), any(), any(), anyBoolean());
    }

    @Test
    @DisplayName("limit 超过上限时按最大条数截断")
    void recommendClampLimit() {
        stubCache(IntStream.range(0, 300).mapToObj(Long::valueOf).toList());

        assertThat(recommendService.recommend(null, 10000)).hasSize(200);
        verifyNoInteractions(userActionMapper);
    }

    @Test
    @DisplayName("limit 小于1时按1条返回")
    void recommendClampLimitLowerBound() {
        stubCache(List.of(1L, 2L, 3L));

        assertThat(recommendService.recommend(null, 0)).containsExactly(1L);
    }

    @Test
    @DisplayName("Redis 不可用时回源数据库，接口不报错")
    void recommendWhenRedisDown() {
        when(redisUtil.get(eq(CacheKey.HOT_POST_LIST), ArgumentMatchers.<TypeReference<List<Long>>>any()))
                .thenThrow(new RuntimeException("redis down"));
        doThrow(new RuntimeException("redis down"))
                .when(redisUtil).set(anyString(), any(), any(), anyBoolean());
        when(userActionMapper.selectHotPosts(any(), anyInt()))
                .thenReturn(List.of(postWeight(7L)));

        assertThat(recommendService.recommend(null, 5)).containsExactly(7L);
    }

    @Test
    @DisplayName("刷新时若无数据则保留旧缓存")
    void refreshSkipWhenEmpty() {
        when(userActionMapper.selectHotPosts(any(), anyInt())).thenReturn(List.of());

        recommendService.refreshHotPosts();

        verify(redisUtil, never()).set(anyString(), any(), any(), anyBoolean());
    }

    @Test
    @DisplayName("刷新有数据时写入缓存")
    void refreshWriteCache() {
        when(userActionMapper.selectHotPosts(any(), anyInt()))
                .thenReturn(List.of(postWeight(55L), postWeight(66L)));

        recommendService.refreshHotPosts();

        verify(redisUtil).set(eq(CacheKey.HOT_POST_LIST), eq(List.of(55L, 66L)), any(), eq(false));
    }

    /**
     * 模拟缓存读取：value 为 null 表示未命中
     */
    private void stubCache(List<Long> value) {
        when(redisUtil.get(eq(CacheKey.HOT_POST_LIST), ArgumentMatchers.<TypeReference<List<Long>>>any()))
                .thenReturn(value);
    }

    private PostWeightDto postWeight(Long postId) {
        return new PostWeightDto(postId, 1L);
    }
}
