-- MySQL 8。先选中已具备创作中心审校字段的库，停写后执行。仅回填尚未分类的历史行。
SET NAMES utf8mb4;
SET @ddl = IF(EXISTS (
    SELECT 1 FROM information_schema.columns
    WHERE table_schema = DATABASE() AND table_name = 'articles' AND column_name = 'creator_managed'
), 'SELECT 1', 'ALTER TABLE articles ADD COLUMN creator_managed TINYINT(1) NULL AFTER status');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 旧库没有记录草稿来源。只有从未送审且由管理员发布的文章沿用后台直接编辑流程。
UPDATE articles a
SET a.creator_managed = CASE
    WHEN a.status = 1 AND a.submitted_at IS NULL AND a.reviewed_by IS NULL
         AND a.reviewed_at IS NULL AND a.review_reason IS NULL
         AND EXISTS (SELECT 1 FROM user_roles ur JOIN roles r ON r.id = ur.role_id
                     WHERE ur.user_id = a.author_id AND r.role_code = 'ROLE_ADMIN')
    THEN 0 ELSE 1 END,
    a.updated_at = a.updated_at
WHERE a.creator_managed IS NULL;

SET @ddl = IF(EXISTS (
    SELECT 1 FROM information_schema.columns
    WHERE table_schema = DATABASE() AND table_name = 'articles'
      AND column_name = 'creator_managed' AND is_nullable = 'YES'
), 'ALTER TABLE articles MODIFY creator_managed TINYINT(1) NOT NULL DEFAULT 0 COMMENT ''创作中心稿件须经审校发布''', 'SELECT 1');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;
