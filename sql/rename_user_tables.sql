-- 仅供旧版数据库升级。先停止旧后端，备份并选中目标库后执行一次，遇到错误请停止。
-- 将所有旧表放在同一条 RENAME TABLE 中，目标表重名时整条语句失败，保留原表。
SET @rename_tables = 'RENAME TABLE `sys_user` TO `users`, `sys_role` TO `roles`, `sys_user_role` TO `user_roles`';
SET @rename_tables = IF(
    EXISTS (SELECT 1 FROM information_schema.tables
            WHERE table_schema = DATABASE() AND table_name = 'sys_user_token'),
    CONCAT(@rename_tables, ', `sys_user_token` TO `user_tokens`'),
    @rename_tables
);
PREPARE rename_users FROM @rename_tables;
EXECUTE rename_users;
DEALLOCATE PREPARE rename_users;

ALTER TABLE `users` RENAME INDEX `uk_sys_user_username` TO `uk_users_username`;
ALTER TABLE `roles` RENAME INDEX `uk_sys_role_code` TO `uk_roles_code`;
ALTER TABLE `user_roles` RENAME INDEX `uk_sys_user_role` TO `uk_user_roles`;

-- 兼容尚未启用令牌登记的旧库。
CREATE TABLE IF NOT EXISTS `user_tokens` (
  `id` BIGINT NOT NULL AUTO_INCREMENT,
  `user_id` BIGINT NOT NULL,
  `token_id` CHAR(36) NOT NULL,
  `expires_at` BIGINT NOT NULL COMMENT 'JWT 到期时间（毫秒时间戳）',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_user_token_id` (`token_id`),
  KEY `idx_user_token_expiry` (`expires_at`),
  KEY `idx_user_token_user` (`user_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
