package com.weave.user;

import com.fasterxml.jackson.core.type.TypeReference;
import com.weave.redis.util.RedisUtil;
import lombok.RequiredArgsConstructor;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.TestConstructor;

import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@SpringBootTest
@RequiredArgsConstructor
@TestConstructor(autowireMode = TestConstructor.AutowireMode.ALL)
public class RedisUtilTest {

    private final RedisUtil redisUtil;

    @Test
    public void testRedisUtil() {
        Map<String, Object> map = new HashMap<>();
        map.put("key", "value");
        List<String> list = List.of("value1", "value2");
        map.put("key2", list);

        redisUtil.set("testHash", map, Duration.ofMinutes(1), false);
    }

    @Test
    public void testGet() {
        Map<String, Object> result = redisUtil.get("testHash", new TypeReference<Map<String, Object>>() {});
        System.out.println(result);
        Object value = result.get("key2");
        System.out.println(value.getClass().getName());
    }

}
