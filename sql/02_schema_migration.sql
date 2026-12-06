SET @brands_has_deleted = (
  SELECT COUNT(*)
  FROM information_schema.COLUMNS
  WHERE TABLE_SCHEMA = DATABASE()
    AND TABLE_NAME = 'brands'
    AND COLUMN_NAME = 'deleted'
);
SET @sql_brands = IF(
  @brands_has_deleted = 0,
  'ALTER TABLE `brands` ADD COLUMN `deleted` TINYINT NOT NULL DEFAULT 0',
  'SELECT 1'
);
PREPARE stmt_brands FROM @sql_brands;
EXECUTE stmt_brands;
DEALLOCATE PREPARE stmt_brands;

SET @devices_has_deleted = (
  SELECT COUNT(*)
  FROM information_schema.COLUMNS
  WHERE TABLE_SCHEMA = DATABASE()
    AND TABLE_NAME = 'devices'
    AND COLUMN_NAME = 'deleted'
);
SET @sql_devices = IF(
  @devices_has_deleted = 0,
  'ALTER TABLE `devices` ADD COLUMN `deleted` TINYINT NOT NULL DEFAULT 0',
  'SELECT 1'
);
PREPARE stmt_devices FROM @sql_devices;
EXECUTE stmt_devices;
DEALLOCATE PREPARE stmt_devices;

CREATE TABLE IF NOT EXISTS `sys_user` (
  `id` BIGINT NOT NULL AUTO_INCREMENT,
  `username` VARCHAR(64) NOT NULL,
  `password` VARCHAR(255) NOT NULL,
  `nickname` VARCHAR(64) NOT NULL,
  `email` VARCHAR(128) NULL DEFAULT NULL,
  `status` TINYINT NOT NULL DEFAULT 1,
  `created_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updated_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `deleted` TINYINT NOT NULL DEFAULT 0,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_sys_user_username` (`username`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS `sys_role` (
  `id` BIGINT NOT NULL AUTO_INCREMENT,
  `role_name` VARCHAR(64) NOT NULL,
  `role_code` VARCHAR(64) NOT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_sys_role_code` (`role_code`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS `sys_user_role` (
  `id` BIGINT NOT NULL AUTO_INCREMENT,
  `user_id` BIGINT NOT NULL,
  `role_id` BIGINT NOT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_sys_user_role` (`user_id`, `role_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS `user_favorites` (
  `id` BIGINT NOT NULL AUTO_INCREMENT,
  `user_id` BIGINT NOT NULL,
  `device_id` BIGINT NOT NULL,
  `created_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_user_favorites_user_device` (`user_id`, `device_id`),
  KEY `idx_user_favorites_user` (`user_id`),
  KEY `idx_user_favorites_device` (`device_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

SET @articles_legacy = (
  SELECT COUNT(*)
  FROM information_schema.TABLES t
  WHERE t.TABLE_SCHEMA = DATABASE()
    AND t.TABLE_NAME = 'articles'
    AND NOT EXISTS (
      SELECT 1
      FROM information_schema.COLUMNS c
      WHERE c.TABLE_SCHEMA = DATABASE()
        AND c.TABLE_NAME = 'articles'
        AND c.COLUMN_NAME = 'related_device_id'
    )
);
SET @sql_drop_legacy_articles = IF(
  @articles_legacy > 0,
  'DROP TABLE `articles`',
  'SELECT 1'
);
PREPARE stmt_articles FROM @sql_drop_legacy_articles;
EXECUTE stmt_articles;
DEALLOCATE PREPARE stmt_articles;

CREATE TABLE IF NOT EXISTS `articles` (
  `id` BIGINT NOT NULL AUTO_INCREMENT,
  `title` VARCHAR(200) NOT NULL,
  `category` VARCHAR(32) NOT NULL,
  `summary` VARCHAR(500) NULL DEFAULT NULL,
  `cover_image` VARCHAR(255) NULL DEFAULT NULL,
  `content` TEXT NOT NULL,
  `related_device_id` BIGINT NULL DEFAULT NULL,
  `author_id` BIGINT NOT NULL,
  `view_count` INT NOT NULL DEFAULT 0,
  `status` TINYINT NOT NULL DEFAULT 1,
  `created_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updated_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `deleted` TINYINT NOT NULL DEFAULT 0,
  PRIMARY KEY (`id`),
  KEY `idx_articles_cat_status_time` (`category`, `status`, `created_at`),
  KEY `idx_articles_related_device` (`related_device_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS `file_info` (
  `id` BIGINT NOT NULL AUTO_INCREMENT,
  `original_name` VARCHAR(255) NOT NULL,
  `stored_name` VARCHAR(255) NOT NULL,
  `relative_url` VARCHAR(255) NOT NULL,
  `file_path` VARCHAR(500) NOT NULL,
  `file_size` BIGINT NOT NULL,
  `content_type` VARCHAR(128) NULL DEFAULT NULL,
  `uploader_id` BIGINT NULL DEFAULT NULL,
  `upload_time` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

INSERT IGNORE INTO `sys_role` (`role_name`, `role_code`) VALUES
('管理员', 'ROLE_ADMIN'),
('普通用户', 'ROLE_USER');

INSERT IGNORE INTO `sys_user` (`username`, `password`, `nickname`, `email`, `status`, `deleted`) VALUES
('admin', '$2a$10$6KXhXb7aboW0y6bNRsvqd.rODq9psIoTHjNN/EZSaEGJ41UhMxpAG', '系统管理员', 'admin@digitalcatalog.local', 1, 0),
('user01', '$2a$10$VLWtFDDuocED.KZVobtr5OaRDtI5xRNDz.2VhLDDljW0Jy80BhEAi', '测试用户', 'user01@digitalcatalog.local', 1, 0);

INSERT IGNORE INTO `sys_user_role` (`user_id`, `role_id`)
SELECT u.id, r.id
FROM `sys_user` u
JOIN `sys_role` r ON r.role_code = 'ROLE_ADMIN'
WHERE u.username = 'admin';

INSERT IGNORE INTO `sys_user_role` (`user_id`, `role_id`)
SELECT u.id, r.id
FROM `sys_user` u
JOIN `sys_role` r ON r.role_code = 'ROLE_USER'
WHERE u.username = 'user01';

INSERT INTO `articles` (`title`, `category`, `summary`, `cover_image`, `content`, `related_device_id`, `author_id`, `view_count`, `status`, `deleted`)
SELECT
  'Apple iPhone 16 Pro 影像与能效深度评测',
  'review',
  '围绕芯片架构、影像焦段与日常续航实测，梳理 iPhone 16 Pro 在旗舰阵营中的核心优势与取舍。',
  'images/phones/apple-iphone-16-pro.jpg',
  'Apple iPhone 16 Pro 在便携机身与旗舰性能之间给出了更均衡的方案。新一代芯片在持续高负载场景下的能效表现更加平稳，配合更成熟的散热结构，长时间录影与多任务切换均保持稳定帧率。\n\n影像系统方面，主摄与长焦焦段的色彩一致性进一步提升，弱光解析力与高动态范围控制表现自然。对看重视频录制稳定性与生态协同的用户而言，它依然是同价位段的稳健选择。',
  (SELECT id FROM `devices` WHERE slug = 'apple-iphone-16-pro' LIMIT 1),
  (SELECT id FROM `sys_user` WHERE username = 'admin' LIMIT 1),
  128,
  1,
  0
FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM `articles` WHERE title = 'Apple iPhone 16 Pro 影像与能效深度评测');

INSERT INTO `articles` (`title`, `category`, `summary`, `cover_image`, `content`, `related_device_id`, `author_id`, `view_count`, `status`, `deleted`)
SELECT
  '主流数码品牌父子层级与产品线演进观察',
  'news',
  '从多品牌并购、子品牌独立到回归协同，拆解 2020 至 2026 年数码厂商的产品矩阵变化。',
  'images/phones/huawei-mate-40.jpg',
  '近七年间，主流数码厂商普遍形成了主品牌冲击高端、子品牌覆盖性价比与细分电竞人群的双线乃至三线布局。例如华为、小米与 Redmi、OPPO 与一加以及中兴、努比亚与红魔的三级协同体系，都在不同价位段形成了清晰区隔。\n\n通过按时间节点精确区分独立期与归属期产品，用户在检索某一大品牌时既能一站式纵览其有效子品牌矩阵，又能准确还原历史独立阶段的归属关系。',
  (SELECT id FROM `devices` WHERE slug = 'huawei-mate-40' LIMIT 1),
  (SELECT id FROM `sys_user` WHERE username = 'admin' LIMIT 1),
  96,
  1,
  0
FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM `articles` WHERE title = '主流数码品牌父子层级与产品线演进观察');

INSERT INTO `articles` (`title`, `category`, `summary`, `cover_image`, `content`, `related_device_id`, `author_id`, `view_count`, `status`, `deleted`)
SELECT
  '2026 数码设备选购与同品类参数对比指南',
  'guide',
  '如何结合处理器规格、屏幕素质、发布年份与参考价格区间，在海量机型中快速缩小选择范围。',
  'images/phones/apple-iphone-16.jpg',
  '选购数码硬件时，先明确核心场景再筛参数是最有效的方法。手机与平板可优先关注处理器代际、屏幕刷新率与电池容量；笔记本与主机处理器则建议结合功耗释放与接口规格综合评估。\n\n在图鉴列表页按品类、父子品牌与预算区间完成初筛后，将 2 至 4 台候选机型加入参数对比并开启仅看不同，就能直观识别关键配置差异，避开参数堆砌带来的决策干扰。',
  (SELECT id FROM `devices` WHERE slug = 'apple-iphone-16' LIMIT 1),
  (SELECT id FROM `sys_user` WHERE username = 'admin' LIMIT 1),
  84,
  1,
  0
FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM `articles` WHERE title = '2026 数码设备选购与同品类参数对比指南');
