-- MySQL 8，先选中已迁移到 users 表的目标库。仅添加两张新表，可重复执行。
CREATE TABLE IF NOT EXISTS `device_corrections` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `user_id` bigint NOT NULL,
  `device_id` bigint NOT NULL,
  `device_name` varchar(160) NOT NULL COMMENT '提交时的设备名，保留已下架设备的工单',
  `field_key` varchar(80) NOT NULL COMMENT 'summary 或 specs.参数名',
  `old_value` text NOT NULL,
  `new_value` varchar(512) NOT NULL,
  `evidence` varchar(512) NOT NULL COMMENT '纠错依据或来源',
  `status` enum('PENDING','WITHDRAWN','APPROVED','REJECTED') NOT NULL DEFAULT 'PENDING',
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updated_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  KEY `idx_correction_mine` (`user_id`,`id`),
  KEY `idx_correction_queue` (`status`,`id`),
  KEY `idx_correction_field` (`device_id`,`field_key`,`user_id`,`status`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='设备单字段纠错工单';

CREATE TABLE IF NOT EXISTS `admin_action_logs` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `operator_id` bigint NOT NULL,
  `target_type` varchar(32) NOT NULL,
  `target_id` bigint NOT NULL,
  `action` varchar(32) NOT NULL,
  `reason` varchar(512) NOT NULL DEFAULT '',
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  KEY `idx_audit_target` (`target_type`,`target_id`),
  KEY `idx_audit_operator` (`operator_id`,`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='管理员操作日志，纠错前后值通过工单快照追溯';
