package com.weave.user;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.weave.redis.annotation.RedisCacheable;
import com.weave.redis.util.RedisUtil;
import lombok.Data;
import lombok.extern.log4j.Log4j2;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.TestConstructor;

import java.util.List;

@Log4j2
@SpringBootTest
@DisplayName("Redis 缓存注解测试（复杂对象）")
@TestConstructor(autowireMode = TestConstructor.AutowireMode.ALL)
class RedisCacheTest {

    @Autowired
    private RedisUtil redisUtil;

    @Data
    static class User {
        private String name;
        private int age;
        private String address;
        private List<String> hobbies;
    }

    @Autowired
    private CacheService cacheService;
    @Autowired
    private ObjectMapper objectMapper;

    @Test
    @DisplayName("缓存注解测试（复杂对象）")
    void testCacheAnnotation() {
        List users = objectMapper.convertValue(cacheService.setUser("1"), List.class);

        System.out.println(users.size());
    }

    @Test
    @DisplayName("缓存注解测试（复杂对象）")
    void testCacheAnnotation2() {
//      List users = redisUtil.get("testCache:1", List.class);
        List<User> users = redisUtil.get("testCache:1", new TypeReference<>() {});
        log.info("users: {}", users);
        String name = users.get(0).getName();
        log.info("name: {}", name);
    }
}
