-- =============================================================
-- V9__add_pipeline_permission.sql
-- 用途：增加 AI 训推流水线权限模块
-- =============================================================

UPDATE role
SET permissions = jsonb_set(
        COALESCE(permissions, '{}'::jsonb),
        '{pipeline}',
        '["create","read","update","retry","cancel"]'::jsonb
    )
WHERE code IN ('PLATFORM_ADMIN', 'TENANT_ADMIN');

UPDATE role
SET permissions = jsonb_set(
        COALESCE(permissions, '{}'::jsonb),
        '{pipeline}',
        '["create","read","retry","cancel"]'::jsonb
    )
WHERE code = 'TRAINER'
  AND NOT (COALESCE(permissions, '{}'::jsonb) ? 'pipeline');

UPDATE role
SET permissions = jsonb_set(
        COALESCE(permissions, '{}'::jsonb),
        '{pipeline}',
        '["read"]'::jsonb
    )
WHERE code = 'OBSERVER'
  AND NOT (COALESCE(permissions, '{}'::jsonb) ? 'pipeline');

COMMENT ON TABLE role IS '角色表；permissions 为模块→操作 JSONB（新增 pipeline 模块）';
