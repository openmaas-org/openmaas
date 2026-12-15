-- AI-MaaS - AI Model as a Service Platform
-- Copyright (c) 2026 清如许 <solomonxu@163.com>
-- SPDX-License-Identifier: Apache-2.0
--
-- V1：智伴（在线助手）P0 表结构：会话 / 消息 / 上下文快照 / 模型配置

-- ---------------- 会话 ----------------
CREATE TABLE conversation (
  id               BIGINT       PRIMARY KEY,
  tenant_id        BIGINT       NOT NULL DEFAULT 0,
  user_id          BIGINT,
  title            VARCHAR(200) NOT NULL DEFAULT '新会话',
  model            VARCHAR(128),
  msg_count        INT          NOT NULL DEFAULT 0,
  last_message_at  TIMESTAMPTZ,
  created_at       TIMESTAMPTZ  NOT NULL DEFAULT now(),
  updated_at       TIMESTAMPTZ  NOT NULL DEFAULT now(),
  deleted          SMALLINT     NOT NULL DEFAULT 0,
  version          INT          NOT NULL DEFAULT 0
);
COMMENT ON TABLE  conversation                 IS '智伴会话头';
COMMENT ON COLUMN conversation.id              IS '主键，雪花 ID';
COMMENT ON COLUMN conversation.tenant_id       IS '租户 ID（行级隔离）';
COMMENT ON COLUMN conversation.user_id         IS '用户 ID，预留（P3 用户级隔离，当前可空）';
COMMENT ON COLUMN conversation.title           IS '会话标题（首条消息截断生成，可重命名）';
COMMENT ON COLUMN conversation.model           IS '本会话使用的模型名快照，可空=使用当前生效配置';
COMMENT ON COLUMN conversation.msg_count       IS '消息条数（含用户与助手）';
COMMENT ON COLUMN conversation.last_message_at IS '最后一条消息时间，用于排序';
COMMENT ON COLUMN conversation.created_at      IS '创建时间';
COMMENT ON COLUMN conversation.updated_at      IS '更新时间';
COMMENT ON COLUMN conversation.deleted         IS '逻辑删除：0 正常 / 1 已删除';
COMMENT ON COLUMN conversation.version         IS '乐观锁版本';
CREATE INDEX idx_conversation_tenant_updated ON conversation (tenant_id, updated_at DESC);
COMMENT ON INDEX idx_conversation_tenant_updated IS '按租户列会话（最近优先）';

-- ---------------- 消息 ----------------
CREATE TABLE message (
  id                    BIGINT      PRIMARY KEY,
  tenant_id             BIGINT      NOT NULL DEFAULT 0,
  conversation_id       BIGINT      NOT NULL,
  role                  VARCHAR(16) NOT NULL,
  content               TEXT        NOT NULL,
  model                 VARCHAR(128),
  prompt_tokens         INT,
  completion_tokens     INT,
  latency_ms            BIGINT,
  success               BOOLEAN     NOT NULL DEFAULT true,
  error_message         VARCHAR(512),
  created_at            TIMESTAMPTZ NOT NULL DEFAULT now(),
  deleted               SMALLINT    NOT NULL DEFAULT 0,
  version               INT         NOT NULL DEFAULT 0
);
COMMENT ON TABLE  message                       IS '智伴消息体（用户/助手）';
COMMENT ON COLUMN message.id                    IS '主键，雪花 ID';
COMMENT ON COLUMN message.tenant_id             IS '租户 ID（行级隔离）';
COMMENT ON COLUMN message.conversation_id       IS '所属会话 ID';
COMMENT ON COLUMN message.role                  IS '角色：user / assistant / system';
COMMENT ON COLUMN message.content               IS '消息内容（Markdown 原文）';
COMMENT ON COLUMN message.model                 IS '实际使用的模型名';
COMMENT ON COLUMN message.prompt_tokens         IS '提示 token 数（可观测/成本）';
COMMENT ON COLUMN message.completion_tokens     IS '生成 token 数（可观测/成本）';
COMMENT ON COLUMN message.latency_ms            IS '模型调用耗时（毫秒）';
COMMENT ON COLUMN message.success               IS '调用是否成功：true 成功 / false 失败';
COMMENT ON COLUMN message.error_message         IS '失败原因（成功可空）';
COMMENT ON COLUMN message.created_at            IS '创建时间';
COMMENT ON COLUMN message.deleted               IS '逻辑删除：0 正常 / 1 已删除';
COMMENT ON COLUMN message.version               IS '乐观锁版本';
CREATE INDEX idx_message_conv_created ON message (tenant_id, conversation_id, created_at);
COMMENT ON INDEX idx_message_conv_created IS '按会话按时间加载消息';

-- ---------------- 上下文快照（P1 上下文感知预留） ----------------
CREATE TABLE context_snapshot (
  id               BIGINT      PRIMARY KEY,
  tenant_id        BIGINT      NOT NULL DEFAULT 0,
  conversation_id  BIGINT,
  page             VARCHAR(64),
  context_json     JSONB,
  created_at       TIMESTAMPTZ NOT NULL DEFAULT now()
);
COMMENT ON TABLE  context_snapshot                 IS '智伴上下文快照（P1 上下文感知预留）';
COMMENT ON COLUMN context_snapshot.id              IS '主键，雪花 ID';
COMMENT ON COLUMN context_snapshot.tenant_id       IS '租户 ID（行级隔离）';
COMMENT ON COLUMN context_snapshot.conversation_id IS '关联会话 ID，可空';
COMMENT ON COLUMN context_snapshot.page            IS '页面标识（路由/功能点）';
COMMENT ON COLUMN context_snapshot.context_json    IS '上下文摘要 JSON';
COMMENT ON COLUMN context_snapshot.created_at      IS '创建时间';
CREATE INDEX idx_context_snapshot_conv ON context_snapshot (tenant_id, conversation_id, created_at);
COMMENT ON INDEX idx_context_snapshot_conv IS '按会话查上下文快照';

-- ---------------- 模型配置（系统级 tenant_id=0，租户级覆盖） ----------------
CREATE TABLE model_config (
  id                BIGINT        PRIMARY KEY,
  tenant_id         BIGINT        NOT NULL DEFAULT 0,
  provider          VARCHAR(64)   NOT NULL,
  base_url          VARCHAR(256)  NOT NULL,
  api_key_cipher    VARCHAR(1024),
  model             VARCHAR(128)  NOT NULL,
  temperature       NUMERIC(3,2)  NOT NULL DEFAULT 0.70,
  max_tokens        INT           NOT NULL DEFAULT 2048,
  is_default        BOOLEAN       NOT NULL DEFAULT false,
  created_at        TIMESTAMPTZ   NOT NULL DEFAULT now(),
  updated_at        TIMESTAMPTZ   NOT NULL DEFAULT now(),
  version           INT           NOT NULL DEFAULT 0
);
COMMENT ON TABLE  model_config                 IS '智伴模型配置（OpenAI 兼容；tenant_id=0 为系统级默认，租户行覆盖）';
COMMENT ON COLUMN model_config.id              IS '主键，雪花 ID';
COMMENT ON COLUMN model_config.tenant_id       IS '租户 ID：0=系统级默认，其余=租户覆盖';
COMMENT ON COLUMN model_config.provider        IS '提供方标识（如 openai/deepseek）';
COMMENT ON COLUMN model_config.base_url        IS 'API Base URL（不含 /chat/completions）';
COMMENT ON COLUMN model_config.api_key_cipher  IS 'API Key 密文（AES-GCM，Base64(IV+cipher)），不落明文';
COMMENT ON COLUMN model_config.model           IS '模型名（如 deepseek-chat）';
COMMENT ON COLUMN model_config.temperature     IS '采样温度（0~2）';
COMMENT ON COLUMN model_config.max_tokens      IS '单次生成上限';
COMMENT ON COLUMN model_config.is_default      IS '是否默认配置';
COMMENT ON COLUMN model_config.created_at      IS '创建时间';
COMMENT ON COLUMN model_config.updated_at      IS '更新时间';
COMMENT ON COLUMN model_config.version         IS '乐观锁版本';
CREATE UNIQUE INDEX uk_model_config_tenant_provider ON model_config (tenant_id, provider);
COMMENT ON INDEX uk_model_config_tenant_provider IS '同租户同提供方唯一';
