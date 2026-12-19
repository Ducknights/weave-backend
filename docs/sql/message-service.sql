-- ============================================================================
-- message-service（消息中心：私信 im + 通知 notification）
-- 从 weave-chat 迁移到 weave-message，并按域给私信表加 im_ 前缀
--
-- 执行顺序很重要：先建库 → 再原子重命名 → 最后建通知表。
-- 旧库不要立即删除，留 7 天观察期。
--
-- ⚠️ 已变更（通知域拆库）：`notification` 表不再属于本库，已迁到独立库 `weave-notification`，
--    迁移脚本见 [notification-db-split.sql](notification-db-split.sql)。
--    本文件第 3 步仅保留给"全新环境需要回退到拆库前形态"的场景，正常部署不要执行。
-- ============================================================================

-- 1. 建新库（字符集与旧库一致）
CREATE DATABASE IF NOT EXISTS `weave-message`
    DEFAULT CHARACTER SET utf8mb4
    COLLATE utf8mb4_general_ci;

-- 2. 原子重命名：RENAME 只改元数据，不复制数据，大表也是瞬间完成
--    前提：三张表都存在。若某个表不存在，整条语句会失败（不会部分执行），
--    此时请先确认 weave-chat 里的实际表名。
RENAME TABLE
    `weave-chat`.`conversation`        TO `weave-message`.`im_conversation`,
    `weave-chat`.`conversation_member` TO `weave-message`.`im_conversation_member`,
    `weave-chat`.`message`             TO `weave-message`.`im_message`;

-- 3. 通知表（已拆库；新环境正常部署请用 notification-db-split.sql，不要执行本段）
CREATE TABLE IF NOT EXISTS `weave-message`.`notification` (
    `id`          BIGINT       NOT NULL AUTO_INCREMENT,
    `user_id`     BIGINT       NOT NULL COMMENT '接收者',
    `type`        VARCHAR(24)  NOT NULL COMMENT 'LIKE/COLLECT/COMMENT/REPLY/FOLLOW/MENTION/AUDIT/CLUB/SYSTEM',
    `biz_type`    VARCHAR(24)  NOT NULL COMMENT 'POST/COMMENT/USER/DRAFT/CLUB/SYSTEM',
    `biz_id`      BIGINT       NULL     COMMENT '目标业务ID，SYSTEM 类可空',
    `actor_id`    BIGINT       NULL     COMMENT '触发者；系统通知为空',
    `actor_count` INT          NOT NULL DEFAULT 1 COMMENT '聚合数量',
    `title`       VARCHAR(128) NULL,
    `content`     VARCHAR(512) NULL     COMMENT '生产者给定文案；空则读取时渲染',
    `payload`     JSON         NULL     COMMENT '前端跳转用结构化数据',
    `is_read`     TINYINT      NOT NULL DEFAULT 0,
    `read_time`   DATETIME     NULL,
    `create_time` DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    `update_time` DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (`id`),
    -- 幂等 + 聚合：同一接收者、同一类型、同一目标的多次互动只保留一行
    UNIQUE KEY `uk_dedup` (`user_id`, `type`, `biz_type`, `biz_id`),
    -- 未读数与列表分页
    KEY `idx_user_read` (`user_id`, `is_read`, `id`),
    -- 按类型筛选
    KEY `idx_user_type` (`user_id`, `type`, `id`),
    -- 定期清理
    KEY `idx_create` (`create_time`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='通知（互动通知 + 系统通知）';

-- 4. 观察期结束后再执行：
-- DROP DATABASE `weave-chat`;

-- ============================================================================
-- 验证
-- ============================================================================
-- SHOW TABLES FROM `weave-message`;
-- SELECT COUNT(*) FROM `weave-message`.`im_message`;
-- SELECT COUNT(*) FROM `weave-message`.`im_conversation_member`;
-- SELECT type, COUNT(*) FROM `weave-message`.`notification` WHERE user_id = 1 AND is_read = 0 GROUP BY type;
