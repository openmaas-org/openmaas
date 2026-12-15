-- AI-MaaS - AI Model as a Service Platform
-- Copyright (c) 2026 清如许 <solomonxu@163.com>
-- SPDX-License-Identifier: Apache-2.0
--
-- V4：租户-角色-用户生命周期（软删除/审计字段/角色权限）

-- ---------------- 租户 ----------------
ALTER TABLE tenant ADD COLUMN IF NOT EXISTS description VARCHAR(255);
ALTER TABLE tenant ADD COLUMN IF NOT EXISTS default_role VARCHAR(64);
ALTER TABLE tenant ADD COLUMN IF NOT EXISTS deleted SMALLINT NOT NULL DEFAULT 0;
ALTER TABLE tenant ADD COLUMN IF NOT EXISTS created_by VARCHAR(64);
ALTER TABLE tenant ADD COLUMN IF NOT EXISTS updated_by VARCHAR(64);
COMMENT ON COLUMN tenant.description  IS '租户描述';
COMMENT ON COLUMN tenant.default_role IS '新用户默认角色码';
COMMENT ON COLUMN tenant.deleted      IS '逻辑删除：0 正常 / 1 已删除';
COMMENT ON COLUMN tenant.created_by   IS '创建人（用户标识）';
COMMENT ON COLUMN tenant.updated_by   IS '更新人（用户标识）';
DROP INDEX IF EXISTS uk_tenant_code;
CREATE UNIQUE INDEX IF NOT EXISTS uk_tenant_code ON tenant (code) WHERE deleted = 0;

-- ---------------- 用户 ----------------
ALTER TABLE sys_user ADD COLUMN IF NOT EXISTS email VARCHAR(128);
ALTER TABLE sys_user ADD COLUMN IF NOT EXISTS deleted SMALLINT NOT NULL DEFAULT 0;
ALTER TABLE sys_user ADD COLUMN IF NOT EXISTS created_by VARCHAR(64);
ALTER TABLE sys_user ADD COLUMN IF NOT EXISTS updated_by VARCHAR(64);
COMMENT ON COLUMN sys_user.email      IS '邮箱';
COMMENT ON COLUMN sys_user.deleted    IS '逻辑删除：0 正常 / 1 已删除';
COMMENT ON COLUMN sys_user.created_by   IS '创建人（用户标识）';
COMMENT ON COLUMN sys_user.updated_by   IS '更新人（用户标识）';
DROP INDEX IF EXISTS uk_sys_user_tenant_username;
CREATE UNIQUE INDEX IF NOT EXISTS uk_sys_user_tenant_username
    ON sys_user (tenant_id, username) WHERE deleted = 0;

-- ---------------- 角色 ----------------
ALTER TABLE role ADD COLUMN IF NOT EXISTS description VARCHAR(255);
ALTER TABLE role ADD COLUMN IF NOT EXISTS is_system BOOLEAN NOT NULL DEFAULT false;
ALTER TABLE role ADD COLUMN IF NOT EXISTS permissions JSONB;
ALTER TABLE role ADD COLUMN IF NOT EXISTS deleted SMALLINT NOT NULL DEFAULT 0;
ALTER TABLE role ADD COLUMN IF NOT EXISTS updated_at TIMESTAMPTZ NOT NULL DEFAULT now();
ALTER TABLE role ADD COLUMN IF NOT EXISTS version INT NOT NULL DEFAULT 0;
ALTER TABLE role ADD COLUMN IF NOT EXISTS created_by VARCHAR(64);
ALTER TABLE role ADD COLUMN IF NOT EXISTS updated_by VARCHAR(64);
COMMENT ON COLUMN role.description IS '角色描述';
COMMENT ON COLUMN role.is_system   IS '是否系统内置角色（不可删除/改名）';
COMMENT ON COLUMN role.permissions IS '权限集合 JSON（模块→操作数组；PLATFORM_ADMIN 为 {"*":["*"]}）';
COMMENT ON COLUMN role.deleted     IS '逻辑删除：0 正常 / 1 已删除';
COMMENT ON COLUMN role.created_by   IS '创建人（用户标识）';
COMMENT ON COLUMN role.updated_by   IS '更新人（用户标识）';
-- builtin → is_system
UPDATE role SET is_system = builtin WHERE builtin IS NOT NULL;
ALTER TABLE role DROP COLUMN IF EXISTS builtin;
DROP INDEX IF EXISTS uk_role_tenant_code;
CREATE UNIQUE INDEX IF NOT EXISTS uk_role_tenant_code ON role (tenant_id, code) WHERE deleted = 0;

-- 回填内置角色权限
UPDATE role SET permissions = '{"*":["*"]}'::jsonb
WHERE code = 'PLATFORM_ADMIN' AND (permissions IS NULL OR permissions = '{}'::jsonb);
UPDATE role SET permissions = '{"tenant":["read","update"],"user":["create","read","update","delete"],"training":["create","read","update","pause","delete"],"inference":["create","read","update","wake","release","delete"],"gpu":["read","release"],"quota":["read","update"],"dataset":["upload","read","delete"],"assistant":["call","read_history","delete_history"]}'::jsonb
WHERE code IN ('TENANT_ADMIN') AND (permissions IS NULL OR permissions = '{}'::jsonb);
UPDATE role SET permissions = '{"training":["create","read","update","pause","delete"],"dataset":["upload","read","delete"],"inference":["read"],"gpu":["read"],"quota":["read"],"assistant":["call","read_history"]}'::jsonb
WHERE code = 'TRAINER' AND (permissions IS NULL OR permissions = '{}'::jsonb);
UPDATE role SET permissions = '{"training":["read"],"inference":["read"],"gpu":["read"],"quota":["read"],"assistant":["call","read_history"]}'::jsonb
WHERE code = 'OBSERVER' AND (permissions IS NULL OR permissions = '{}'::jsonb);
UPDATE role SET permissions = '{}'::jsonb WHERE permissions IS NULL;

-- 为新角色码预置（若缺失；tenant_id=0 内置）
INSERT INTO role (id, tenant_id, code, name, is_system, permissions, created_at, updated_at, version)
SELECT (SELECT coalesce(max(id),0) FROM role) + row_number() OVER (), 0, code, code, true,
       CASE code
         WHEN 'TRAINER' THEN '{"training":["create","read","update","pause","delete"],"dataset":["upload","read","delete"],"inference":["read"],"gpu":["read"],"quota":["read"],"assistant":["call","read_history"]}'::jsonb
         ELSE '{"training":["read"],"inference":["read"],"gpu":["read"],"quota":["read"],"assistant":["call","read_history"]}'::jsonb
       END,
       now(), now(), 0
FROM (VALUES ('TRAINER'), ('OBSERVER')) AS t(code)
WHERE NOT EXISTS (SELECT 1 FROM role r WHERE r.tenant_id = 0 AND r.code = t.code);
