/*
 Navicat Premium Dump SQL

 Source Server         : test
 Source Server Type    : MySQL
 Source Server Version : 80044 (8.0.44)
 Source Host           : localhost:3306
 Source Schema         : device_db

 Target Server Type    : MySQL
 Target Server Version : 80044 (8.0.44)
 File Encoding         : 65001

 Date: 16/12/2026 17:29:03
*/

SET NAMES utf8mb4;
SET FOREIGN_KEY_CHECKS = 0;

-- ----------------------------
-- Table structure for sys_user
-- ----------------------------
DROP TABLE IF EXISTS `sys_user`;
CREATE TABLE `sys_user`  (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `username` varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NOT NULL,
  `password` varchar(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NOT NULL,
  `nickname` varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NOT NULL,
  `email` varchar(128) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NULL DEFAULT NULL,
  `status` tinyint NOT NULL DEFAULT 1,
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updated_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `deleted` tinyint NOT NULL DEFAULT 0,
  PRIMARY KEY (`id`) USING BTREE,
  UNIQUE INDEX `uk_sys_user_username`(`username` ASC) USING BTREE
) ENGINE = InnoDB AUTO_INCREMENT = 16 CHARACTER SET = utf8mb4 COLLATE = utf8mb4_unicode_ci ROW_FORMAT = Dynamic;

-- ----------------------------
-- Records of sys_user
-- ----------------------------
INSERT INTO `sys_user` VALUES (1, 'admin', '$2a$10$6KXhXb7aboW0y6bNRsvqd.rODq9psIoTHjNN/EZSaEGJ41UhMxpAG', '系统管理员', 'admin@digitalcatalog.local', 1, '2026-12-06 23:44:33', '2026-12-06 23:44:33', 0);
INSERT INTO `sys_user` VALUES (2, 'user01', '$2a$10$VLWtFDDuocED.KZVobtr5OaRDtI5xRNDz.2VhLDDljW0Jy80BhEAi', '测试用户', 'user01@digitalcatalog.local', 1, '2026-12-06 23:44:33', '2026-12-08 22:56:26', 0);
INSERT INTO `sys_user` VALUES (5, 'user001', '$2a$10$d9DGo5evJDgK4LCZ4qSXEu6CbcVvgCWq/XhlnhPmL8ySOtIJfJb1y', 'user001', '123456@qq.com', 1, '2026-12-08 21:39:08', '2026-12-08 21:40:13', 0);
INSERT INTO `sys_user` VALUES (6, 'manba', '$2a$10$utqyTTv2lQiHcC1MaDVz0un75mMFhqCgwMrkcOfwtG/Ve6FrnZQTe', 'manba', '11@qq.com', 1, '2026-12-08 21:39:08', '2026-12-08 21:40:13', 0);
INSERT INTO `sys_user` VALUES (7, 'user003', '$2a$10$utqyTTv2lQiHcC1MaDVz0un75mMFhqCgwMrkcOfwtG/Ve6FrnZQTe', 'user003', 'user003@qq.com', 1, '2026-12-08 21:39:08', '2026-12-08 21:40:13', 0);
INSERT INTO `sys_user` VALUES (8, 'man', '$2a$10$utqyTTv2lQiHcC1MaDVz0un75mMFhqCgwMrkcOfwtG/Ve6FrnZQTe', 'man', '114@qq.com', 1, '2026-12-08 21:39:08', '2026-12-08 21:40:13', 0);
INSERT INTO `sys_user` VALUES (9, 'gin', '$2a$10$utqyTTv2lQiHcC1MaDVz0un75mMFhqCgwMrkcOfwtG/Ve6FrnZQTe', 'gin', 'cole36620@gmail.com', 1, '2026-12-08 21:39:08', '2026-12-08 21:40:13', 0);
INSERT INTO `sys_user` VALUES (10, 'gin1', '$2a$10$utqyTTv2lQiHcC1MaDVz0un75mMFhqCgwMrkcOfwtG/Ve6FrnZQTe', 'gin1', 'gin@gmail.com', 1, '2026-12-08 21:39:08', '2026-12-08 21:40:13', 0);
INSERT INTO `sys_user` VALUES (11, 'admin1', '$2a$10$utqyTTv2lQiHcC1MaDVz0un75mMFhqCgwMrkcOfwtG/Ve6FrnZQTe', 'admin1', 'admin@gmail.com', 1, '2026-12-08 21:39:08', '2026-12-08 21:40:13', 0);
INSERT INTO `sys_user` VALUES (12, '2024010533', '$2a$10$utqyTTv2lQiHcC1MaDVz0un75mMFhqCgwMrkcOfwtG/Ve6FrnZQTe', '2024010533', NULL, 1, '2026-12-08 21:39:08', '2026-12-08 21:40:13', 0);
INSERT INTO `sys_user` VALUES (13, '2024010537', '$2a$10$utqyTTv2lQiHcC1MaDVz0un75mMFhqCgwMrkcOfwtG/Ve6FrnZQTe', '2024010537', NULL, 1, '2026-12-08 21:39:08', '2026-12-08 21:40:13', 0);
INSERT INTO `sys_user` VALUES (14, '2024010523', '$2a$10$utqyTTv2lQiHcC1MaDVz0un75mMFhqCgwMrkcOfwtG/Ve6FrnZQTe', '2024010523', NULL, 1, '2026-12-08 21:39:08', '2026-12-08 21:40:13', 0);
INSERT INTO `sys_user` VALUES (15, 'gin45', '$2a$10$gA7VbydiywGZ1A8zE1iVouAjzq5DKNwrv.ibczESv2EJBFd50NpDO', 'gin45', NULL, 1, '2026-12-08 22:30:50', '2026-12-08 22:30:50', 0);

SET FOREIGN_KEY_CHECKS = 1;
