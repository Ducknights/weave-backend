package com.weave.model.util;

import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * 事务提交后执行 —— 用于"先落库、提交后再发 MQ/推送"。
 * <p>
 * 直接在 {@code @Transactional} 方法里发 MQ 有一个经典缺陷：事务回滚时消息已经发出去了，
 * 消费端会去查一条不存在的数据（幽灵消息 / 幽灵通知）。这里统一改成提交后再发。
 * 当前没有事务时（例如被非事务方法调用）立即执行。
 */
public final class AfterCommit {

    private AfterCommit() {
    }

    public static void run(Runnable action) {
        if (action == null) {
            return;
        }
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    action.run();
                }
            });
        } else {
            action.run();
        }
    }
}