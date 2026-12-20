-- 仅修复本地测试库。业务库只读，同名且只有一个明确角色的账号才参与补齐。
-- 已有关联、停用或已删除的账号均跳过。重复执行不覆盖任何已有授权。
START TRANSACTION;
INSERT INTO device_db_test.user_roles (user_id, role_id)
SELECT u.id, target.id
FROM device_db_test.users u
JOIN device_db.users source_user ON source_user.username = u.username
JOIN device_db.user_roles link ON link.user_id = source_user.id
JOIN device_db.roles source_role ON source_role.id = link.role_id
JOIN device_db_test.roles target ON target.role_code = source_role.role_code
WHERE DATABASE() = 'device_db_test'
  AND u.deleted = 0 AND u.status = 1
  AND source_user.deleted = 0 AND source_user.status = 1
  AND source_role.role_code IN ('ROLE_USER', 'ROLE_ADMIN')
  AND NOT EXISTS (SELECT 1 FROM device_db.user_roles other
                  WHERE other.user_id = source_user.id AND other.role_id <> link.role_id)
  AND NOT EXISTS (SELECT 1 FROM device_db_test.user_roles present WHERE present.user_id = u.id);
COMMIT;
