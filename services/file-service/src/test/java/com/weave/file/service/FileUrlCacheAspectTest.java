package com.weave.file.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.weave.minio.util.MinioUtil;
import com.weave.redis.aspect.CacheAspect;
import com.weave.redis.util.RedisUtil;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.redisson.api.RLock;
import org.redisson.api.RedissonClient;
import org.springframework.aop.aspectj.annotation.AspectJProxyFactory;

import java.time.Duration;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * 验证 {@link FileUrlCacheService} 上的 {@code @RedisCacheable} 真的生效。
 * <p>
 * 不依赖真实 Redis / MinIO：用 {@link AspectJProxyFactory} 把切面织进代理，
 * Redis 与 MinIO 都是 mock。它盯的是三件容易悄悄坏掉的事：
 * <ol>
 *   <li>注解被代理（不是同类内部调用，否则 AOP 直接失效、每次都重新签名）；</li>
 *   <li>SpEL {@code #key + ':' + #expiry} 能解析出参数名并拼进缓存 key（依赖 {@code -parameters}）；</li>
 *   <li>缓存命中时不再调用 MinIO。</li>
 * </ol>
 */
class FileUrlCacheAspectTest {

    private static final String KEY = "res/1001/202412/6f1c2d9e.jpg";
    private static final String SIGNED = "http://localhost:9000/post/res/1001/202412/6f1c2d9e.jpg?X-Amz-Signature=abc";

    private MinioUtil minioUtil;
    private RedisUtil redisUtil;
    private FileUrlCacheService proxy;

    @BeforeEach
    void setUp() throws InterruptedException {
        minioUtil = mock(MinioUtil.class);
        redisUtil = mock(RedisUtil.class);
        RedissonClient redissonClient = mock(RedissonClient.class);
        RLock lock = mock(RLock.class);
        when(redissonClient.getLock(anyString())).thenReturn(lock);
        when(lock.tryLock()).thenReturn(true);
        when(lock.isHeldByCurrentThread()).thenReturn(true);
        when(minioUtil.getPresignedUrl(anyString(), anyInt())).thenReturn(SIGNED);

        AspectJProxyFactory factory = new AspectJProxyFactory(new FileUrlCacheService(minioUtil));
        factory.addAspect(new CacheAspect(redisUtil, new ObjectMapper(), redissonClient));
        proxy = factory.getProxy();
    }

    @Test
    @DisplayName("未命中：签名一次并把结果写进缓存，key 里同时含对象 Key 与 expiry")
    void missSignsOnceAndCachesWithExpiryInKey() {
        String url = proxy.sign(KEY, 3600);

        assertThat(url).isEqualTo(SIGNED);
        verify(minioUtil, times(1)).getPresignedUrl(KEY, 3600);

        ArgumentCaptor<String> keyCaptor = ArgumentCaptor.forClass(String.class);
        verify(redisUtil).set(keyCaptor.capture(), eq(SIGNED), any(Duration.class), eq(false));
        assertThat(keyCaptor.getValue())
                .as("缓存 key 必须带上 expiry，否则先要 7 天再要 1 小时会拿到同一个长链接")
                .contains(KEY)
                .contains("3600");
    }

    @Test
    @DisplayName("命中：直接返回缓存值，不再调用 MinIO")
    void hitSkipsSigning() {
        when(redisUtil.get(anyString(), any(com.fasterxml.jackson.databind.JavaType.class))).thenReturn(SIGNED);

        assertThat(proxy.sign(KEY, 3600)).isEqualTo(SIGNED);
        verifyNoInteractions(minioUtil);
    }

    @Test
    @DisplayName("同一 Key 不同 expiry 落到不同缓存 key")
    void differentExpiryProducesDifferentCacheKeys() {
        proxy.sign(KEY, 3600);
        proxy.sign(KEY, 86400);

        ArgumentCaptor<String> keyCaptor = ArgumentCaptor.forClass(String.class);
        verify(redisUtil, times(2)).set(keyCaptor.capture(), any(), any(Duration.class), eq(false));
        List<String> keys = keyCaptor.getAllValues();
        assertThat(keys).hasSize(2);
        assertThat(keys.get(0)).isNotEqualTo(keys.get(1));
        assertThat(keys.get(0)).endsWith("3600");
        assertThat(keys.get(1)).endsWith("86400");
    }
}