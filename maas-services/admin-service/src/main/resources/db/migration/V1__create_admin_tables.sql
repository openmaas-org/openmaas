-- AI-MaaS - AI Model as a Service Platform
-- Copyright (c) 2026 清如许 <solomonxu@163.com>
-- SPDX-License-Identifier: Apache-2.0
--
-- V1：管理面表结构：租户 / 用户 / 角色 / 用户角色 / 审计日志 / 系统设置

-- ---------------- 租户 ----------------
CREATE TABLE tenant (
  id          BIGINT       PRIMARY KEY,
  code        VARCHAR(64)  NOT NULL,
  name        VARCHAR(128) NOT NULL,
  status      VARCHAR(16)  NOT NULL DEFAULT 'active',
  quota_json  JSONB,
  created_at  TIMESTAMPTZ  NOT NULL DEFAULT now(),
  updated_at  TIMESTAMPTZ  NOT NULL DEFAULT now(),
  version     INT          NOT NULL DEFAULT 0
);
COMMENT ON TABLE  tenant            IS '租户';
COMMENT ON COLUMN tenant.id         IS '主键，雪花 ID';
COMMENT ON COLUMN tenant.code       IS '租户编码（唯一）';
COMMENT ON COLUMN tenant.name       IS '租户名称';
COMMENT ON COLUMN tenant.status     IS '状态：active/disabled';
COMMENT ON COLUMN tenant.quota_json IS '配额 JSON（P4 计量/限额预留）';
COMMENT ON COLUMN tenant.created_at IS '创建时间';
COMMENT ON COLUMN tenant.updated_at IS '更新时间';
COMMENT ON COLUMN tenant.version    IS '乐观锁版本';
CREATE UNIQUE INDEX uk_tenant_code ON tenant (code);
COMMENT ON INDEX uk_tenant_code IS '租户编码唯一';

-- ---------------- 用户 ----------------
CREATE TABLE sys_user (
  id                   BIGINT       PRIMARY KEY,
  tenant_id            BIGINT       NOT NULL DEFAULT 0,
  username             VARCHAR(64)  NOT NULL,
  display_name         VARCHAR(128),
  password_hash        VARCHAR(128) NOT NULL,
  status               VARCHAR(16)  NOT NULL DEFAULT 'active',
  is_platform_admin    BOOLEAN      NOT NULL DEFAULT false,
  must_change_password BOOLEAN      NOT NULL DEFAULT false,
  last_login_at        TIMESTAMPTZ,
  created_at           TIMESTAMPTZ  NOT NULL DEFAULT now(),
  updated_at           TIMESTAMPTZ  NOT NULL DEFAULT now(),
  version              INT          NOT NULL DEFAULT 0
);
COMMENT ON TABLE  sys_user                      IS '平台用户';
COMMENT ON COLUMN sys_user.id                   IS '主键，雪花 ID';
COMMENT ON COLUMN sys_user.tenant_id            IS '租户 ID（0=平台）';
COMMENT ON COLUMN sys_user.username             IS '登录名（租户内唯一）';
COMMENT ON COLUMN sys_user.display_name         IS '显示名';
COMMENT ON COLUMN sys_user.password_hash        IS 'BCrypt 密码散列';
COMMENT ON COLUMN sys_user.status               IS '状态：active/disabled';
COMMENT ON COLUMN sys_user.is_platform_admin    IS '是否平台管理员（跨租户）';
COMMENT ON COLUMN sys_user.must_change_password IS '是否需要强制改密';
COMMENT ON COLUMN sys_user.last_login_at        IS '最后登录时间';
COMMENT ON COLUMN sys_user.created_at           IS '创建时间';
COMMENT ON COLUMN sys_user.updated_at           IS '更新时间';
COMMENT ON COLUMN sys_user.version              IS '乐观锁版本';
CREATE UNIQUE INDEX uk_sys_user_tenant_username ON sys_user (tenant_id, username);
COMMENT ON INDEX uk_sys_user_tenant_username IS '同租户登录名唯一';

-- ---------------- 角色 ----------------
CREATE TABLE role (
  id         BIGINT       PRIMARY KEY,
  tenant_id  BIGINT       NOT NULL DEFAULT 0,
  code       VARCHAR(64)  NOT NULL,
  name       VARCHAR(128) NOT NULL,
  builtin    BOOLEAN      NOT NULL DEFAULT false,
  created_at TIMESTAMPTZ  NOT NULL DEFAULT now()
);
COMMENT ON TABLE  role            IS '角色';
COMMENT ON COLUMN role.id         IS '主键，雪花 ID';
COMMENT ON COLUMN role.tenant_id  IS '租户 ID（0=平台内置）';
COMMENT ON COLUMN role.code       IS '角色码：PLATFORM_ADMIN/TENANT_ADMIN/USER';
COMMENT ON COLUMN role.name       IS '角色名';
COMMENT ON COLUMN role.builtin    IS '是否内置角色（不可删除）';
COMMENT ON COLUMN role.created_at IS '创建时间';
CREATE UNIQUE INDEX uk_role_tenant_code ON role (tenant_id, code);
COMMENT ON INDEX uk_role_tenant_code IS '同租户角色码唯一';

-- ---------------- 用户角色 ----------------
CREATE TABLE user_role (
  user_id BIGINT NOT NULL,
  role_id BIGINT NOT NULL,
  PRIMARY KEY (user_id, role_id)
);
COMMENT ON TABLE  user_role         IS '用户角色关联';
COMMENT ON COLUMN user_role.user_id IS '用户 ID';
COMMENT ON COLUMN user_role.role_id IS '角色 ID';

-- ---------------- 审计日志 ----------------
CREATE TABLE audit_log (
  id          BIGINT       PRIMARY KEY,
  tenant_id   BIGINT       NOT NULL DEFAULT 0,
  user_id     VARCHAR(64),
  username    VARCHAR(64),
  action      VARCHAR(64)  NOT NULL,
  resource    VARCHAR(64),
  resource_id VARCHAR(64),
  detail_json JSONB,
  ip          VARCHAR(64),
  user_agent  VARCHAR(256),
  created_at  TIMESTAMPTZ  NOT NULL DEFAULT now()
);
COMMENT ON TABLE  audit_log             IS '管理操作审计日志';
COMMENT ON COLUMN audit_log.id          IS '主键，雪花 ID';
COMMENT ON COLUMN audit_log.tenant_id   IS '租户 ID';
COMMENT ON COLUMN audit_log.user_id     IS '操作者 ID（JWT subject）';
COMMENT ON COLUMN audit_log.username    IS '操作者登录名';
COMMENT ON COLUMN audit_log.action      IS '动作：create/update/delete/login/reset-password 等';
COMMENT ON COLUMN audit_log.resource    IS '资源类型：user/role/tenant/config';
COMMENT ON COLUMN audit_log.resource_id IS '资源 ID';
COMMENT ON COLUMN audit_log.detail_json IS '详情 JSON';
COMMENT ON COLUMN audit_log.ip          IS '来源 IP';
COMMENT ON COLUMN audit_log.user_agent  IS 'User-Agent';
COMMENT ON COLUMN audit_log.created_at  IS '创建时间';
CREATE INDEX idx_audit_log_tenant_created ON audit_log (tenant_id, created_at DESC);
COMMENT ON INDEX idx_audit_log_tenant_created IS '按租户按时间查审计';

-- ---------------- 系统设置 ----------------
CREATE TABLE system_setting (
  id           BIGINT        PRIMARY KEY,
  tenant_id    BIGINT        NOT NULL DEFAULT 0,
  config_key   VARCHAR(128)  NOT NULL,
  config_value VARCHAR(2048),
  encrypted    BOOLEAN       NOT NULL DEFAULT false,
  updated_at   TIMESTAMPTZ   NOT NULL DEFAULT now()
);
COMMENT ON TABLE  system_setting              IS '系统设置（键值；tenant_id=0 全局默认）';
COMMENT ON COLUMN system_setting.id           IS '主键，雪花 ID';
COMMENT ON COLUMN system_setting.tenant_id    IS '租户 ID';
COMMENT ON COLUMN system_setting.config_key   IS '配置键';
COMMENT ON COLUMN system_setting.config_value IS '配置值（encrypted=true 时为密文）';
COMMENT ON COLUMN system_setting.encrypted    IS '是否加密存储';
COMMENT ON COLUMN system_setting.updated_at   IS '更新时间';
CREATE UNIQUE INDEX uk_system_setting_tenant_key ON system_setting (tenant_id, config_key);
COMMENT ON INDEX uk_system_setting_tenant_key IS '同租户配置键唯一';
