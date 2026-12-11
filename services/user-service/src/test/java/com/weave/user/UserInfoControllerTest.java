package com.weave.user;

import org.junit.jupiter.api.Test;

class UserInfoControllerTest {

    int change(int x) {
        x = 20;
        return x;
    }

    @Test
    void contextLoads() {
        int a = 10;
        long b = 20L;
        System.out.println(a < b);
    }
}