-- 增量迁移脚本：为已有数据库补充 ai_runtime_config 表（支持管理后台动态配置 AI 运行参数，API Key 采用 AES-GCM 密文存储）
CREATE TABLE IF NOT EXISTS `ai_runtime_config` (
  `id` tinyint NOT NULL COMMENT '固定单行配置主键（固定为 1）',
  `openai_base_url` varchar(255) NOT NULL DEFAULT '' COMMENT '在线接口地址',
  `openai_api_protocol` varchar(24) NOT NULL DEFAULT 'chat' COMMENT '在线接口协议：chat / responses / anthropic',
  `openai_api_key_enc` varchar(512) NULL DEFAULT NULL COMMENT 'AES-GCM 加密后的在线 API Key；NULL 表示回退环境变量，空串表示显式清空',
  `openai_model` varchar(120) NOT NULL DEFAULT '' COMMENT '在线对话模型名',
  `openai_embedding_model` varchar(120) NOT NULL DEFAULT '' COMMENT '在线向量模型名（空则降级关键词检索）',
  `ollama_base_url` varchar(255) NOT NULL DEFAULT '' COMMENT '本地 Ollama 服务地址',
  `ollama_model` varchar(120) NOT NULL DEFAULT '' COMMENT '本地 Ollama 对话模型名',
  `ollama_embedding_model` varchar(120) NOT NULL DEFAULT '' COMMENT '本地 Ollama 向量模型名',
  `rate_limit_per_minute` int NOT NULL DEFAULT 20 COMMENT '单用户/来源每分钟限流阈值',
  `memory_max_messages` int NOT NULL DEFAULT 12 COMMENT '多轮记忆保留消息条数',
  `memory_ttl_minutes` bigint NOT NULL DEFAULT 120 COMMENT '多轮记忆过期分钟数',
  `version` bigint NOT NULL DEFAULT 1 COMMENT '乐观锁版本号',
  `updated_by` bigint NULL DEFAULT NULL COMMENT '最后修改管理员 ID',
  `updated_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  KEY `idx_ai_cfg_updated_by` (`updated_by`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='AI 助手运行时动态配置表（单行）';
