-- ============================================================================
-- 通知域拆库：`weave-message`.`notification`  →  `weave-notification`.`notification`
--
-- 背景：通知与私信在代码上早已互不依赖，但表还挤在同一个库里。
--       拆库后两个服务各自持有独立的数据源，连接池/慢查询/备份/迁移互不影响。
--
-- 前提：MySQL 是同一个实例（当前开发环境满足），此时用 RENAME TABLE：
--       只改元数据、不复制数据，大表也是瞬间完成，且是原子的。
--       跨实例的做法见文件末尾。
--
-- 注意：本脚本只搬表，<b>不修改任何字段与索引</b>；uk_dedup / idx_user_read 全部保留。
-- ============================================================================

-- ---------- 0. 迁移前预检查 ----------
SELECT COUNT(*) AS rows_before FROM `weave-message`.`notification`;

-- ---------- 1. 建库（字符集与旧库一致） ----------
CREATE DATABASE IF NOT EXISTS `weave-notification`
    DEFAULT CHARACTER SET utf8mb4
    COLLATE utf8mb4_general_ci;

-- ---------- 2. 原子搬迁 ----------
RENAME TABLE `weave-message`.`notification` TO `weave-notification`.`notification`;

-- ---------- 3. 验证 ----------
SHOW TABLES FROM `weave-notification`;
SELECT COUNT(*) AS rows_after FROM `weave-notification`.`notification`;
-- 唯一键与索引必须还在（幂等/聚合/分页都靠它们）
SHOW INDEX FROM `weave-notification`.`notification`;
-- 业务侧自检：某用户的未读分布
SELECT type, COUNT(*) AS cnt
FROM `weave-notification`.`notification`
WHERE user_id = 1 AND is_read = 0
GROUP BY type;

-- ---------- 4. 回滚（只回滚数据位置，不改代码时可用） ----------
-- RENAME TABLE `weave-notification`.`notification` TO `weave-message`.`notification`;
--
-- 提醒：回滚表之后还要把 notification-service 的 datasource 指回 `weave-message`，
--       否则服务启动即报 "Unknown database" 或 "Table doesn't exist"。

-- ============================================================================
-- 附：MySQL 不在同一实例时（不能 RENAME）
-- ============================================================================
-- 1) 目标实例建库 + 建表：
--
-- CREATE DATABASE IF NOT EXISTS `weave-notification`
--     DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci;
--
-- CREATE TABLE IF NOT EXISTS `weave-notification`.`notification` (
--     `id`          BIGINT       NOT NULL AUTO_INCREMENT,
--     `user_id`     BIGINT       NOT NULL COMMENT '接收者',
--     `type`        VARCHAR(24)  NOT NULL COMMENT 'LIKE/COMMENT/REPLY/FOLLOW/SYSTEM',
--     `biz_type`    VARCHAR(24)  NOT NULL COMMENT 'POST/COMMENT/USER/DRAFT/CLUB/SYSTEM',
--     `biz_id`      BIGINT       NULL     COMMENT '目标业务ID，SYSTEM 类可空',
--     `actor_id`    BIGINT       NULL     COMMENT '触发者；系统通知为空',
--     `actor_count` INT          NOT NULL DEFAULT 1 COMMENT '聚合数量',
--     `title`       VARCHAR(128) NULL,
--     `content`     VARCHAR(512) NULL     COMMENT '生产者给定文案；空则读取时渲染',
--     `payload`     JSON         NULL     COMMENT '前端跳转用结构化数据',
--     `is_read`     TINYINT      NOT NULL DEFAULT 0,
--     `read_time`   DATETIME     NULL,
--     `create_time` DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
--     `update_time` DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
--     PRIMARY KEY (`id`),
--     UNIQUE KEY `uk_dedup` (`user_id`, `type`, `biz_type`, `biz_id`),
--     KEY `idx_user_read` (`user_id`, `is_read`, `id`),
--     KEY `idx_user_type` (`user_id`, `type`, `id`),
--     KEY `idx_create` (`create_time`)
-- ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='通知（互动通知 + 系统通知）';
--
-- 2) 导出 + 导入：
--    mysqldump -h <src> -u root -p weave-message notification > notification.sql
--    mysql     -h <dst> -u root -p weave-notification < notification.sql
--
-- 3) 校验（行数、最大 id、索引）一致后再切流量：
--    SELECT COUNT(*), MAX(id) FROM `weave-notification`.`notification`;
--
-- 4) 迁移期间通知仍在写入：务必先停 notification-service 的消费者，或在低峰期做，
--    否则会丢"停机窗口内新产生的通知"。毕业设计环境直接停机迁移即可。