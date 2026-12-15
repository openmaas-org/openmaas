-- 为租户管理员增加 imagegen 模块权限（平台管理员仍为 *:*）。
UPDATE role
SET permissions = jsonb_set(permissions, '{imagegen}', '["create","read","update"]'::jsonb)
WHERE code = 'TENANT_ADMIN'
  AND permissions IS NOT NULL
  AND NOT (permissions ? 'imagegen');

COMMENT ON TABLE role IS '角色表；permissions 为模块→操作 JSONB（新增 imagegen 模块）';
