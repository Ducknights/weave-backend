package com.weave.user;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.redisson.api.RLock;
import org.redisson.api.RedissonClient;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

@SpringBootTest
@DisplayName("Redisson 分布式锁测试")
public class RedissionLockTest {

    @Autowired
    private RedissonClient redissonClient;

    @Test
    @DisplayName("测试分布式锁的获取与释放")
    public void testLockAndUnlock() {
        String lockKey = "test:lock:" + System.currentTimeMillis();
        RLock lock = redissonClient.getLock(lockKey);

        try {
            // 1. 获取锁
            boolean locked = lock.tryLock(100, 10, TimeUnit.SECONDS);
            assertTrue(locked, "获取锁失败");

            // 2. 验证已获取
            assertTrue(lock.isHeldByCurrentThread(), "当前线程没有持有锁");
            System.out.println("成功获取锁: " + lockKey);

        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new RuntimeException("获取锁时被中断", e);
        } finally {
            // 3. 释放锁
            if (lock.isHeldByCurrentThread()) {
                lock.unlock();
                System.out.println("成功释放锁: " + lockKey);
            }
        }
    }

    @Test
    @DisplayName("测试多线程竞争分布式锁")
    public void testMultiThreadLockCompetition() throws InterruptedException {
        String lockKey = "test:competition:lock:" + System.currentTimeMillis();
        AtomicInteger counter = new AtomicInteger(0);
        int threadCount = 10;
        CountDownLatch latch = new CountDownLatch(threadCount);
        ExecutorService executor = Executors.newFixedThreadPool(threadCount);

        for (int i = 0; i < threadCount; i++) {
            final int threadId = i;
            executor.submit(() -> {
                RLock lock = redissonClient.getLock(lockKey);
                try {
                    // 每个线程获取锁，增加计数器，然后释放
                    if (lock.tryLock(5, 5, TimeUnit.SECONDS)) {
                        try {
                            // 模拟业务操作
                            int current = counter.incrementAndGet();
                            System.out.println("线程 " + threadId + " 获得锁，计数器值: " + current);
                        } finally {
                            lock.unlock();
                        }
                    } else {
                        System.out.println("线程 " + threadId + " 获取锁失败");
                    }
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                } finally {
                    latch.countDown();
                }
            });
        }

        // 等待所有线程完成
        latch.await(30, TimeUnit.SECONDS);
        executor.shutdown();

        // 验证计数器最终值为 10（每个线程都成功执行了自增操作）
        assertEquals(threadCount, counter.get(), "最终的计数值应该是 " + threadCount + "，但实际是 " + counter.get());
        System.out.println("多线程竞争测试完成，最终计数值: " + counter.get());
    }
}
