package com.weave.user;


import com.weave.redis.annotation.RedisCacheable;
import lombok.Data;
import lombok.extern.log4j.Log4j2;
import org.springframework.stereotype.Service;

import java.util.List;

@Log4j2
@Service
public class CacheService {

    @Data
    static class User {
        private String name;
        private int age;
        private String address;
        private List<String> hobbies;
    }

    @RedisCacheable(value = "testCache", key = "#id")
    public List<User> setUser(String id) {
        log.info("未命中缓存");

        User user1 = new User();
        user1.setName("Weave");
        user1.setAge(18);
        user1.setAddress("Shanghai");
        user1.setHobbies(List.of("Coding", "Reading", "Traveling"));

        User user2 = new User();
        user2.setName("Weave");
        user2.setAge(18);
        user2.setAddress("Shanghai");
        user2.setHobbies(List.of("Coding", "Reading", "Traveling"));
        return List.of(user1, user2);
    }
}
