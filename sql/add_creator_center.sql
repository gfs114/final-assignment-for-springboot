-- MySQL 8：为独立创作中心（/creator）与三角色体系（USER / REVIEWER / ADMIN）增量迁移，可重复安全执行。
-- 使用方式：先选中目标库（如 device_db 或 device_db_test）后再执行本脚本。

SET NAMES utf8mb4;

-- 1. 新增认证测评人角色（普通用户也可进入创作中心投稿，认证测评人额外展示官方认证标识）
INSERT IGNORE INTO `roles` (`role_name`, `role_code`) VALUES
('认证测评人', 'ROLE_REVIEWER');

-- 2. 预置认证测评人演示账号 reviewer01 / 123456（若已存在则跳过）
INSERT IGNORE INTO `users` (`username`, `password`, `nickname`, `email`, `status`, `deleted`) VALUES
('reviewer01', '$2a$10$bEh2Sug7h.XZ7BkZLW5qzenKpUlMrxd4l9Y8oasNwS2qTpPXvkUMe', '认证测评人', 'reviewer01@digitalcatalog.local', 1, 0);

INSERT IGNORE INTO `user_roles` (`user_id`, `role_id`)
SELECT u.id, r.id
FROM `users` u
JOIN `roles` r ON r.role_code = 'ROLE_REVIEWER'
WHERE u.username = 'reviewer01';

-- 3. 扩展 articles 表审校流转字段（0草稿 / 1已发布 / 2待审核 / 3已退回）
ALTER TABLE `articles`
  MODIFY COLUMN `status` TINYINT NOT NULL DEFAULT 0 COMMENT '状态：0草稿/1已发布/2待审核/3已退回';

SET @sql = (
  SELECT IF(
    EXISTS(SELECT 1 FROM INFORMATION_SCHEMA.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'articles' AND COLUMN_NAME = 'review_reason'),
    'SELECT 1',
    'ALTER TABLE `articles` ADD COLUMN `review_reason` VARCHAR(500) NULL DEFAULT NULL COMMENT ''审核退回/处理说明'' AFTER `status`'
  )
);
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @sql = (
  SELECT IF(
    EXISTS(SELECT 1 FROM INFORMATION_SCHEMA.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'articles' AND COLUMN_NAME = 'submitted_at'),
    'SELECT 1',
    'ALTER TABLE `articles` ADD COLUMN `submitted_at` DATETIME NULL DEFAULT NULL COMMENT ''最近一次提交审核时间'' AFTER `review_reason`'
  )
);
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @sql = (
  SELECT IF(
    EXISTS(SELECT 1 FROM INFORMATION_SCHEMA.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'articles' AND COLUMN_NAME = 'reviewed_by'),
    'SELECT 1',
    'ALTER TABLE `articles` ADD COLUMN `reviewed_by` BIGINT NULL DEFAULT NULL COMMENT ''最近审核管理员 ID'' AFTER `submitted_at`'
  )
);
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @sql = (
  SELECT IF(
    EXISTS(SELECT 1 FROM INFORMATION_SCHEMA.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'articles' AND COLUMN_NAME = 'reviewed_at'),
    'SELECT 1',
    'ALTER TABLE `articles` ADD COLUMN `reviewed_at` DATETIME NULL DEFAULT NULL COMMENT ''最近审核时间'' AFTER `reviewed_by`'
  )
);
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- 4. 补充创作者查询与管理员审核队列索引
SET @sql = (
  SELECT IF(
    EXISTS(SELECT 1 FROM INFORMATION_SCHEMA.STATISTICS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'articles' AND INDEX_NAME = 'idx_articles_author_status_time'),
    'SELECT 1',
    'ALTER TABLE `articles` ADD KEY `idx_articles_author_status_time` (`author_id`, `status`, `updated_at`)'
  )
);
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @sql = (
  SELECT IF(
    EXISTS(SELECT 1 FROM INFORMATION_SCHEMA.STATISTICS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'articles' AND INDEX_NAME = 'idx_articles_status_submitted'),
    'SELECT 1',
    'ALTER TABLE `articles` ADD KEY `idx_articles_status_submitted` (`status`, `submitted_at`)'
  )
);
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;
