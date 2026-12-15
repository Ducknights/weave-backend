package com.weave.message.notification.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.weave.message.notification.mapper.NotificationMapper;
import com.weave.message.notification.model.vo.UnreadCountVo;
import com.weave.model.util.CacheKeyUtil;
import com.weave.redis.constant.CacheKey;
import com.weave.redis.util.RedisUtil;
import lombok.RequiredArgsConstructor;
import lombok.extern.log4j.Log4j2;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 未读数缓存。
 * <p>
 * 这里刻意<b>不用 INCR/DECR 维护计数器</b>：聚合写入（ON DUPLICATE KEY UPDATE）会让
 * "这条到底是新未读还是本来就是未读"变得难以判定，计数器一旦漂移就只能靠人修。
 * 改成"DB 计数 + 60 秒缓存 + 任何写操作直接删缓存"：
 * 数字永远以数据库为准，最坏情况只是多一次 COUNT，不存在对不上的可能。
 */
@Log4j2
@Service
@RequiredArgsConstructor
public class NotificationUnreadCache {

    private static final Duration CACHE_TTL = Duration.ofSeconds(60);

    private final RedisUtil redisUtil;
    private final NotificationMapper notificationMapper;

    private String key(Long userId) {
        return CacheKeyUtil.buildCacheKey(CacheKey.NOTIFICATION_UNREAD, userId);
    }

    /**
     * 读取未读数（缓存优先）
     */
    public UnreadCountVo get(Long userId) {
        if (userId == null) {
            return UnreadCountVo.builder().build();
        }
        try {
            UnreadCountVo cached = redisUtil.getForRedisJson(key(userId), new TypeReference<UnreadCountVo>() {
            });
            if (cached != null) {
                return cached;
            }
        } catch (Exception e) {
            log.warn("读取通知未读缓存失败，回退数据库: userId={}", userId, e);
        }
        UnreadCountVo computed = computeFromDb(userId);
        try {
            redisUtil.setForRedisJson(key(userId), computed, CACHE_TTL);
        } catch (Exception e) {
            log.warn("写入通知未读缓存失败: userId={}", userId, e);
        }
        return computed;
    }

    /**
     * 任何写操作后调用：直接失效，下次读自然重算
     */
    public void evict(Long userId) {
        if (userId == null) {
            return;
        }
        try {
            redisUtil.delete(key(userId));
        } catch (Exception e) {
            log.warn("失效通知未读缓存失败: userId={}", userId, e);
        }
    }

    private UnreadCountVo computeFromDb(Long userId) {
        List<Map<String, Object>> rows = notificationMapper.countUnreadByType(userId);
        Map<String, Long> byType = new LinkedHashMap<>();
        long total = 0L;
        for (Map<String, Object> row : rows) {
            if (row == null) {
                continue;
            }
            String type = stringValue(row, "type");
            long count = longValue(row, "cnt");
            if (type == null) {
                continue;
            }
            byType.put(type, count);
            total += count;
        }
        return UnreadCountVo.builder().total(total).byType(byType).build();
    }

    /**
     * 兼容不同 JDBC 驱动对列标签大小写的处理
     */
    private String stringValue(Map<String, Object> row, String column) {
        Object value = row.get(column);
        if (value == null) {
            value = row.get(column.toUpperCase(Locale.ROOT));
        }
        return value == null ? null : String.valueOf(value);
    }

    private long longValue(Map<String, Object> row, String column) {
        Object value = row.get(column);
        if (value == null) {
            value = row.get(column.toUpperCase(Locale.ROOT));
        }
        return value instanceof Number number ? number.longValue() : 0L;
    }
}