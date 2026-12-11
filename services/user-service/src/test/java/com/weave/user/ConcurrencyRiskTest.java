package com.weave.user;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertNotEquals;

@DisplayName("并发场景下不加锁的危险性测试")
public class ConcurrencyRiskTest {

    @Test
    @DisplayName("演示多线程不加锁导致的数据竞争 (Race Condition)")
    public void testRaceConditionWithoutLock() throws InterruptedException {
        // 增加线程数量，放缓执行速度，强制触发上下文切换
        int threadCount = 50;
        int incrementPerThread = 20;
        int targetCount = threadCount * incrementPerThread; // 1000

        // 使用数组包装以在 Lambda 中修改
        int[] counterWrapper = {0}; 
        
        CountDownLatch latch = new CountDownLatch(threadCount);
        ExecutorService executor = Executors.newFixedThreadPool(threadCount);

        for (int i = 0; i < threadCount; i++) {
            executor.submit(() -> {
                try {
                    for (int j = 0; j < incrementPerThread; j++) {
                        // 模拟：读取 -> 暂停（模拟业务处理耗时） -> 写入
                        int temp = counterWrapper[0]; 
                        
                        // 关键：强制 CPU 切换到其他线程，打破原子性
                        // 这是复现竞态条件的核心，强制让多个线程在 "读" 和 "写" 之间重叠
                        try {
                            Thread.sleep(1); 
                        } catch (InterruptedException e) {
                            Thread.currentThread().interrupt();
                        }
                        
                        counterWrapper[0] = temp + 1;
                    }
                } finally {
                    latch.countDown();
                }
            });
        }

        latch.await(10, TimeUnit.SECONDS);
        executor.shutdown();

        int finalCount = counterWrapper[0];
        System.out.println("期望的计数 (Target): " + targetCount);
        System.out.println("实际的计数 (Actual): " + finalCount);
        
        // 断言：最终结果一定不等于期望值
        assertNotEquals(targetCount, finalCount, 
            "不加锁的情况下，多线程竞争最终计数竟然等于期望值 " + targetCount + "，这在并发环境下几乎不可能发生！");
    }

    @Test
    @DisplayName("测试Fail-Fast 机制")
    public void testFailFastMechanism() throws InterruptedException {
        // 同一线程对一个集合进行修改
        ArrayList<String> list = new ArrayList<>();
        list.add("A");
        list.add("B");
        list.add("C");
        System.out.println("原始列表: " + list);
        list.forEach(item -> {
            System.out.println("元素: " + item);
            list.remove(item);
        });
        System.out.println("修改后的列表: " + list);
    }
}
