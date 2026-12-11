package com.weave.redis.util.handler;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * 处理 Redis List 类型操作
 * <p>每个元素单独序列化为 JSON 字符串存储，因此元素可以是任意可序列化对象；null 元素会被忽略。
 * <p>每次写入都会刷新整个 key 的过期时间。
 */
@RequiredArgsConstructor
public class ListRedisHandler {

    private final StringRedisTemplate stringRedisTemplate;
    @Qualifier("redisObjectMapper")
    private final ObjectMapper redisObjectMapper;
    private final RedisHelper redisHelper;

    /**
     * 向列表右侧追加元素
     * <p>value 为 {@link Collection} 时按迭代顺序追加多个元素
     */
    public <T> void add(String key, T value, Duration duration, boolean isRandom) {
        List<String> jsonValues = serializeEach(value);
        if (jsonValues.isEmpty()) {return;}
        stringRedisTemplate.opsForList().rightPushAll(key, jsonValues);
        stringRedisTemplate.expire(key, effectiveDuration(duration, isRandom));
    }

    /**
     * 批量 向多个列表右侧各追加一个元素，使用Pipelined管道
     * <p>key 或 value 为 null 的条目会被跳过
     */
    public <T> void add(Map<String, T> map, Duration duration, boolean isRandom) {
        if (map == null || map.isEmpty()) {return;}
        Duration newDuration = effectiveDuration(duration, isRandom);

        stringRedisTemplate.executePipelined((RedisCallback<Object>) connection -> {
            for (Map.Entry<String, T> entry : map.entrySet()) {
                if (entry.getKey() == null || entry.getValue() == null) {continue;}
                stringRedisTemplate.opsForList().rightPush(entry.getKey(), serialize(entry.getValue()));
                stringRedisTemplate.expire(entry.getKey(), newDuration);
            }
            return null;
        });
    }

    /**
     * 获取列表中的全部元素，自动将JSON字符串反序列化为对象
     *
     * @return key 不存在时返回空列表
     */
    public <T> List<T> get(String key, TypeReference<T> typeReference) {
        List<String> jsonValues = stringRedisTemplate.opsForList().range(key, 0, -1);
        return deserializeAll(jsonValues, typeReference);
    }

    /**
     * 批量获取多个列表，自动将JSON字符串反序列化为对象，使用Pipelined管道
     *<p><b style="color: #d9534f;">注意：</b>调用方务必使用 <code>map.containsKey(key)</code> 判断是否命中。
     */
    @SuppressWarnings("unchecked")
    public <T> Map<String, List<T>> get(List<String> keys, TypeReference<T> typeReference) {
        // 去空和去重
        List<String> distinctKeys = keys.stream()
                .filter(Objects::nonNull)
                .distinct()
                .toList();
        if (distinctKeys.isEmpty()) {
            return new LinkedHashMap<>();
        }

        // 使用Pipelined管道
        List<Object> rawResults = stringRedisTemplate.executePipelined((RedisCallback<Object>) connection -> {
            for (String key : distinctKeys) {
                stringRedisTemplate.opsForList().range(key, 0, -1);
            }
            return null;
        });

        Map<String, List<T>> result = new LinkedHashMap<>(distinctKeys.size());
        for (int i = 0; i < distinctKeys.size(); i++) {
            List<String> jsonValues = (List<String>) rawResults.get(i);
            // 未命中（key 不存在或列表为空）直接跳过，丢弃key
            if (jsonValues == null || jsonValues.isEmpty()) {continue;}
            result.put(distinctKeys.get(i), deserializeAll(jsonValues, typeReference));
        }
        return result;
    }

    /**
     * 按 isRandom 决定是否叠加随机秒数，防止缓存雪崩
     */
    private Duration effectiveDuration(Duration duration, boolean isRandom) {
        return isRandom ? redisHelper.randomDuration(duration) : duration;
    }

    /**
     * 将单个对象序列化为JSON字符串
     */
    private String serialize(Object value) {
        try {
            return redisObjectMapper.writeValueAsString(value);
        } catch (JsonProcessingException e) {
            throw new RuntimeException("序列化失败", e);
        }
    }

    /**
     * 逐个序列化为JSON字符串，value 为集合时展开，null 元素被忽略
     */
    private List<String> serializeEach(Object value) {
        Collection<?> values = (value instanceof Collection<?> collection)
                ? collection
                : Collections.singletonList(value);
        List<String> jsonValues = new ArrayList<>(values.size());
        for (Object item : values) {
            if (item == null) {continue;}
            jsonValues.add(serialize(item));
        }
        return jsonValues;
    }

    /**
     * 将JSON字符串列表逐个反序列化为对象
     */
    private <T> List<T> deserializeAll(List<String> jsonValues, TypeReference<T> typeReference) {
        if (jsonValues == null || jsonValues.isEmpty()) {
            return new ArrayList<>();
        }
        List<T> result = new ArrayList<>(jsonValues.size());
        for (String json : jsonValues) {
            try {
                result.add(redisObjectMapper.readValue(json, typeReference));
            } catch (JsonProcessingException e) {
                throw new RuntimeException("反序列化失败", e);
            }
        }
        return result;
    }
}
