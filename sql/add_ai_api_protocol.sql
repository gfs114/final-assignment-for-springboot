-- 增量迁移脚本：为 ai_runtime_config 增加在线接口协议字段（chat / responses / anthropic）
SET @col_exists := (
  SELECT COUNT(*)
    FROM information_schema.COLUMNS
   WHERE TABLE_SCHEMA = DATABASE()
     AND TABLE_NAME = 'ai_runtime_config'
     AND COLUMN_NAME = 'openai_api_protocol'
);

SET @ddl := IF(
  @col_exists = 0,
  "ALTER TABLE `ai_runtime_config` ADD COLUMN `openai_api_protocol` varchar(24) NOT NULL DEFAULT 'chat' COMMENT '在线接口协议：chat / responses / anthropic' AFTER `openai_base_url`",
  'SELECT 1'
);
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;
