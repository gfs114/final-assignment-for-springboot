-- MySQL 8。选中业务库后执行。共享行只记录文章和知识文档的提交代次。
CREATE TABLE IF NOT EXISTS ai_knowledge_revision (
  id TINYINT NOT NULL PRIMARY KEY,
  revision BIGINT NOT NULL DEFAULT 0 COMMENT '已提交的知识内容版本'
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
INSERT IGNORE INTO ai_knowledge_revision (id, revision) VALUES (1, 0);
