-- 增量清理脚本：移除 device_skus.zol_id 遗留字段及索引，并清理 devices.summary 中的 ZOL 来源字样
SET @idx_exists := (
  SELECT COUNT(*) FROM information_schema.STATISTICS
  WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'device_skus' AND INDEX_NAME = 'idx_device_skus_zol_id'
);
SET @sql_drop_idx := IF(@idx_exists > 0, 'ALTER TABLE `device_skus` DROP INDEX `idx_device_skus_zol_id`', 'SELECT 1');
PREPARE stmt_idx FROM @sql_drop_idx;
EXECUTE stmt_idx;
DEALLOCATE PREPARE stmt_idx;

SET @col_exists := (
  SELECT COUNT(*) FROM information_schema.COLUMNS
  WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'device_skus' AND COLUMN_NAME = 'zol_id'
);
SET @sql_drop_col := IF(@col_exists > 0, 'ALTER TABLE `device_skus` DROP COLUMN `zol_id`', 'SELECT 1');
PREPARE stmt_col FROM @sql_drop_col;
EXECUTE stmt_col;
DEALLOCATE PREPARE stmt_col;

UPDATE `devices`
SET `summary` = REPLACE(`summary`, '在ZOL在售', '推出的')
WHERE `summary` LIKE '%在ZOL在售%';
