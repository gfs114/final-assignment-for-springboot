-- MySQL 8，可重复执行：为收藏双向 CAS 撤销提供与收藏写操作同事务持久化的单调业务版本号表。
CREATE TABLE IF NOT EXISTS `user_favorite_versions` (
  `user_id` bigint NOT NULL,
  `device_id` bigint NOT NULL,
  `version` bigint NOT NULL DEFAULT 0,
  `updated_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`user_id`, `device_id`),
  KEY `idx_fav_ver_device` (`device_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='用户-设备收藏单调业务版本号，与收藏写操作同事务持久化以实现跨页双向 CAS 撤销';
