-- MySQL 8，先选中已备份的业务库并停止写入。只补并发字段，不重建表或覆盖现有数据。
-- 兼容已扩展的 AI 知识库、在线协议字段和历史备份表。两表任一不兼容时整体跳过。
SET NAMES utf8mb4;
SET @ready = (
    SELECT COUNT(*) = 2 FROM information_schema.tables
    WHERE table_schema = DATABASE() AND table_name IN ('articles', 'devices')
      AND table_type = 'BASE TABLE'
) AND NOT EXISTS (
    SELECT 1 FROM information_schema.columns
    WHERE table_schema = DATABASE()
      AND (table_name, column_name) IN (('articles', 'submission_version'), ('devices', 'edit_version'))
      AND (column_type <> 'bigint' OR is_nullable <> 'NO' OR COALESCE(column_default, '') <> '0' OR extra <> '')
);

SET @ddl = IF(@ready AND NOT EXISTS (
    SELECT 1 FROM information_schema.columns
    WHERE table_schema = DATABASE() AND table_name = 'articles' AND column_name = 'submission_version'
), 'ALTER TABLE articles ADD COLUMN submission_version BIGINT NOT NULL DEFAULT 0 COMMENT ''送审轮次''', 'DO 0');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

SET @ddl = IF(@ready AND NOT EXISTS (
    SELECT 1 FROM information_schema.columns
    WHERE table_schema = DATABASE() AND table_name = 'devices' AND column_name = 'edit_version'
), 'ALTER TABLE devices ADD COLUMN edit_version BIGINT NOT NULL DEFAULT 0 COMMENT ''设备编辑版本''', 'DO 0');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

SELECT IF(@ready, 'OK', 'SKIPPED: check target database and version column definitions') AS migration_status;
