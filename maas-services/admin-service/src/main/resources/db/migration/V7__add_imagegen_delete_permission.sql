-- 为租户管理员补充 imagegen 删除权限（平台管理员仍为 *:*）。
UPDATE role
SET permissions = jsonb_set(
        permissions,
        '{imagegen}',
        (permissions->'imagegen') || '["delete"]'::jsonb
    )
WHERE code = 'TENANT_ADMIN'
  AND permissions ? 'imagegen'
  AND NOT (permissions->'imagegen' ? 'delete');

COMMENT ON TABLE role IS '角色表；permissions 为模块→操作 JSONB（imagegen 增加 delete）';
