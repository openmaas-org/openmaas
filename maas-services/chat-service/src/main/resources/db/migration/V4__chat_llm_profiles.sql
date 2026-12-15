-- AI-MaaS - AI Model as a Service Platform
-- Copyright (c) 2026 清如许 <solomonxu@163.com>
-- SPDX-License-Identifier: Apache-2.0
--
-- V4：租户 external LLM 配置、数据出境确认与平台 allowlist

ALTER TABLE chat_agent_profile ADD COLUMN model_profile_id BIGINT;
COMMENT ON COLUMN chat_agent_profile.model_profile_id IS '角色指定 external profile；空=租户默认/平台默认';

CREATE TABLE chat_llm_policy (
  tenant_id        BIGINT       PRIMARY KEY,
  external_enabled BOOLEAN      NOT NULL DEFAULT false,
  egress_acked_at  TIMESTAMPTZ,
  acked_by         BIGINT,
  updated_at       TIMESTAMPTZ  NOT NULL DEFAULT now()
);
COMMENT ON TABLE  chat_llm_policy IS '租户 external LLM 数据出境确认';
COMMENT ON COLUMN chat_llm_policy.tenant_id IS '租户 ID';
COMMENT ON COLUMN chat_llm_policy.external_enabled IS '是否允许 external LLM';
COMMENT ON COLUMN chat_llm_policy.egress_acked_at IS '数据出境确认时间';
COMMENT ON COLUMN chat_llm_policy.acked_by IS '确认用户 ID';
COMMENT ON COLUMN chat_llm_policy.updated_at IS '更新时间';

CREATE TABLE chat_model_profile (
  id               BIGINT       PRIMARY KEY,
  tenant_id        BIGINT       NOT NULL,
  name             VARCHAR(64)  NOT NULL,
  provider         VARCHAR(32)  NOT NULL DEFAULT 'external',
  base_url         VARCHAR(512) NOT NULL,
  model            VARCHAR(128) NOT NULL,
  api_key_cipher   VARCHAR(2048),
  temperature      NUMERIC(3,2) NOT NULL DEFAULT 0.70,
  max_tokens       INT          NOT NULL DEFAULT 2048,
  is_default       BOOLEAN      NOT NULL DEFAULT false,
  created_by       BIGINT,
  updated_by       BIGINT,
  created_at       TIMESTAMPTZ  NOT NULL DEFAULT now(),
  updated_at       TIMESTAMPTZ  NOT NULL DEFAULT now(),
  version          INT          NOT NULL DEFAULT 0
);
COMMENT ON TABLE  chat_model_profile IS '租户 external LLM 模型配置';
COMMENT ON COLUMN chat_model_profile.id IS '主键，雪花 ID';
COMMENT ON COLUMN chat_model_profile.tenant_id IS '租户 ID';
COMMENT ON COLUMN chat_model_profile.name IS '配置名称';
COMMENT ON COLUMN chat_model_profile.provider IS '提供方标识';
COMMENT ON COLUMN chat_model_profile.base_url IS 'OpenAI 兼容 Base URL';
COMMENT ON COLUMN chat_model_profile.model IS '模型名';
COMMENT ON COLUMN chat_model_profile.api_key_cipher IS 'API Key 密文（AES-GCM）';
COMMENT ON COLUMN chat_model_profile.temperature IS '采样温度';
COMMENT ON COLUMN chat_model_profile.max_tokens IS '生成上限';
COMMENT ON COLUMN chat_model_profile.is_default IS '是否租户默认';
COMMENT ON COLUMN chat_model_profile.created_by IS '创建人';
COMMENT ON COLUMN chat_model_profile.updated_by IS '更新人';
COMMENT ON COLUMN chat_model_profile.created_at IS '创建时间';
COMMENT ON COLUMN chat_model_profile.updated_at IS '更新时间';
COMMENT ON COLUMN chat_model_profile.version IS '乐观锁版本';
CREATE UNIQUE INDEX uk_chat_model_profile_name ON chat_model_profile (tenant_id, name);
COMMENT ON INDEX uk_chat_model_profile_name IS '同租户配置名唯一';
CREATE UNIQUE INDEX uk_chat_model_profile_default ON chat_model_profile (tenant_id)
  WHERE is_default = true;
COMMENT ON INDEX uk_chat_model_profile_default IS '同租户仅一个默认配置';

CREATE TABLE chat_external_allowlist (
  id         BIGINT       PRIMARY KEY,
  host       VARCHAR(255) NOT NULL,
  created_by BIGINT,
  created_at TIMESTAMPTZ  NOT NULL DEFAULT now()
);
COMMENT ON TABLE  chat_external_allowlist IS 'external LLM 允许域名（平台管理员维护）';
COMMENT ON COLUMN chat_external_allowlist.id IS '主键，雪花 ID';
COMMENT ON COLUMN chat_external_allowlist.host IS '允许的 host（不含 scheme）';
COMMENT ON COLUMN chat_external_allowlist.created_by IS '创建人';
COMMENT ON COLUMN chat_external_allowlist.created_at IS '创建时间';
CREATE UNIQUE INDEX uk_chat_external_allowlist_host ON chat_external_allowlist (host);
COMMENT ON INDEX uk_chat_external_allowlist_host IS 'host 唯一';

CREATE TABLE chat_llm_audit (
  id          BIGINT       PRIMARY KEY,
  tenant_id   BIGINT       NOT NULL,
  actor       VARCHAR(128),
  action      VARCHAR(64)  NOT NULL,
  detail_json JSONB,
  created_at  TIMESTAMPTZ  NOT NULL DEFAULT now()
);
COMMENT ON TABLE  chat_llm_audit IS 'LLM 配置/数据出境审计';
COMMENT ON COLUMN chat_llm_audit.id IS '主键，雪花 ID';
COMMENT ON COLUMN chat_llm_audit.tenant_id IS '租户 ID';
COMMENT ON COLUMN chat_llm_audit.actor IS '操作人';
COMMENT ON COLUMN chat_llm_audit.action IS '动作';
COMMENT ON COLUMN chat_llm_audit.detail_json IS '详情（不含密钥）';
COMMENT ON COLUMN chat_llm_audit.created_at IS '创建时间';
CREATE INDEX idx_chat_llm_audit_tenant ON chat_llm_audit (tenant_id, created_at DESC);
COMMENT ON INDEX idx_chat_llm_audit_tenant IS '按租户审计时间线';
