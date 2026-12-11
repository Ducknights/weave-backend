-- =============================================================
-- 草稿资源直传改造 DDL
-- 执行库：weave-draft
-- 说明：
--   1) draft_resource 增加文件元数据列（可用于审计与前端展示）
--   2) draft_upload_record 记录直传文件，供保存草稿时标记引用、定时清理孤儿文件
-- =============================================================

ALTER TABLE draft_resource
    ADD COLUMN file_size BIGINT NULL COMMENT '文件大小（字节）',
    ADD COLUMN content_type VARCHAR(100) NULL COMMENT '文件 MIME 类型';

CREATE TABLE IF NOT EXISTS draft_upload_record (
    id           BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
    user_id      BIGINT       NOT NULL COMMENT '上传用户ID',
    object_name  VARCHAR(255) NOT NULL COMMENT '对象 Key',
    file_size    BIGINT       NULL COMMENT '文件大小（字节），上传完成后由 stat 回填',
    content_type VARCHAR(100) NOT NULL COMMENT 'MIME 类型',
    status       VARCHAR(20)  NOT NULL DEFAULT 'PENDING' COMMENT 'PENDING/REFERENCED',
    created_time DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    updated_time DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    PRIMARY KEY (id),
    UNIQUE KEY uk_object_name (object_name),
    KEY idx_status_created (status, created_time)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4 COMMENT ='直传文件登记表';
