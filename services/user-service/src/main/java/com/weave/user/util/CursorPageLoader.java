package com.weave.user.util;

import com.weave.redis.util.RedisUtil;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.util.CollectionUtils;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.function.IntFunction;

/**
 * 游标分页取记录 —— 缓存优先，未命中查库并回填
 */
@Component
@RequiredArgsConstructor
public class CursorPageLoader {

    private final RedisUtil redisUtil;

    /**
     * 取本页记录
     *
     * @param cacheKey 缓存键
     * @param cursorId 游标（上一页最后一条的记录ID）
     * @param limit    每页条数
     * @param ttl      缓存有效期
     * @param dbLoader 查库回调，入参为查询条数，返回 目标ID -> 记录ID（按记录ID降序）
     */
    public CursorRecords load(String cacheKey, Long cursorId, Integer limit, Duration ttl,
                              IntFunction<Map<Long, Long>> dbLoader) {
        // 每页最多20条，防止OOM
        int size = Math.min(limit, 20);
        // 多取一条用于判断是否还有下一页
        Map<Long, Long> records = getRecords(cacheKey, cursorId, size + 1, ttl, dbLoader);
        if (CollectionUtils.isEmpty(records)) {
            return new CursorRecords(Collections.emptyList(), null, false);
        }
        // 裁剪掉多取的那一条，游标取本页最后一条的记录ID
        List<Long> ids = new ArrayList<>(size);
        Long nextCursorId = null;
        for (Map.Entry<Long, Long> record : records.entrySet()) {
            if (ids.size() == size) break;
            ids.add(record.getKey());
            nextCursorId = record.getValue();
        }
        return new CursorRecords(ids, nextCursorId, records.size() > size);
    }

    /**
     * 先按游标读缓存（分数即记录ID），未命中则查库并回填
     */
    private Map<Long, Long> getRecords(String cacheKey, Long cursorId, int limit, Duration ttl,
                                       IntFunction<Map<Long, Long>> dbLoader) {
        Map<String, Double> cache = redisUtil.getMembersWithScoresFromZSetByCursor(cacheKey, cursorId, limit, true);
        if (!cache.isEmpty()) {
            Map<Long, Long> records = new LinkedHashMap<>(cache.size());
            cache.forEach((targetId, score) -> records.put(Long.valueOf(targetId), score.longValue()));
            return records;
        }
        Map<Long, Long> records = dbLoader.apply(limit);
        if (CollectionUtils.isEmpty(records)) {
            return Collections.emptyMap();
        }
        // 回填缓存
        Map<Long, Double> targetIdWithScore = new LinkedHashMap<>(records.size());
        records.forEach((targetId, recordId) -> targetIdWithScore.put(targetId, recordId.doubleValue()));
        redisUtil.addToZSet(cacheKey, targetIdWithScore, ttl);
        return records;
    }

    /**
     * 按 ids 顺序重排物化结果，查不到的记录直接丢弃
     */
    public static <T> List<T> sortByIds(List<Long> ids, Function<T, Long> idGetter, List<T> items) {
        Map<Long, T> itemMap = new HashMap<>(items.size());
        for (T item : items) {
            itemMap.put(idGetter.apply(item), item);
        }
        List<T> sorted = new ArrayList<>(ids.size());
        for (Long id : ids) {
            T item = itemMap.get(id);
            if (item != null) {
                sorted.add(item);
            }
        }
        return sorted;
    }

    /**
     * 本页记录
     *
     * @param ids      本页目标ID（按记录ID降序）
     * @param cursorId 下一页游标（本页最后一条的记录ID）
     * @param hasNext  是否还有下一页
     */
    public record CursorRecords(List<Long> ids, Long cursorId, boolean hasNext) {
    }
}
