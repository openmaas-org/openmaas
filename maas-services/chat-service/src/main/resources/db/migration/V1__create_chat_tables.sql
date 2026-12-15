-- AI-MaaS - AI Model as a Service Platform
-- Copyright (c) 2026 清如许 <solomonxu@163.com>
-- SPDX-License-Identifier: Apache-2.0
--
-- V1：对话示范应用 M0.0 文本链路
-- 参与者 / 角色卡 / 会话 / 消息 / turn / durable event

CREATE TABLE chat_participant (
  id             BIGINT       PRIMARY KEY,
  tenant_id      BIGINT       NOT NULL DEFAULT 0,
  kind           VARCHAR(16)  NOT NULL,
  code           VARCHAR(64),
  user_id        BIGINT,
  display_name   VARCHAR(100) NOT NULL,
  avatar_url     VARCHAR(512),
  created_at     TIMESTAMPTZ  NOT NULL DEFAULT now(),
  updated_at     TIMESTAMPTZ  NOT NULL DEFAULT now(),
  deleted        SMALLINT     NOT NULL DEFAULT 0,
  version        INT          NOT NULL DEFAULT 0
);
COMMENT ON TABLE  chat_participant IS '对话参与者（真人/机器人）';
COMMENT ON COLUMN chat_participant.id IS '主键，雪花 ID';
COMMENT ON COLUMN chat_participant.tenant_id IS '租户 ID（行级隔离）';
COMMENT ON COLUMN chat_participant.kind IS '类型：HUMAN / BOT';
COMMENT ON COLUMN chat_participant.code IS '内置机器人角色编码（真人可空）';
COMMENT ON COLUMN chat_participant.user_id IS '真人用户 ID（机器人可空）';
COMMENT ON COLUMN chat_participant.display_name IS '显示名称';
COMMENT ON COLUMN chat_participant.avatar_url IS '头像地址（可空）';
COMMENT ON COLUMN chat_participant.created_at IS '创建时间';
COMMENT ON COLUMN chat_participant.updated_at IS '更新时间';
COMMENT ON COLUMN chat_participant.deleted IS '逻辑删除：0 正常 / 1 已删除';
COMMENT ON COLUMN chat_participant.version IS '乐观锁版本';
CREATE UNIQUE INDEX uk_chat_participant_bot_code ON chat_participant (tenant_id, code)
  WHERE code IS NOT NULL AND deleted = 0;
COMMENT ON INDEX uk_chat_participant_bot_code IS '同租户机器人角色编码唯一';
CREATE UNIQUE INDEX uk_chat_participant_human ON chat_participant (tenant_id, user_id)
  WHERE user_id IS NOT NULL AND deleted = 0;
COMMENT ON INDEX uk_chat_participant_human IS '同租户真人用户唯一';
CREATE INDEX idx_chat_participant_tenant ON chat_participant (tenant_id, kind, deleted);
COMMENT ON INDEX idx_chat_participant_tenant IS '按租户/类型列参与者';

CREATE TABLE chat_agent_profile (
  id              BIGINT       PRIMARY KEY,
  tenant_id       BIGINT       NOT NULL DEFAULT 0,
  participant_id  BIGINT       NOT NULL,
  system_prompt   TEXT         NOT NULL,
  greeting        TEXT,
  voice_id        VARCHAR(64),
  speech_speed    NUMERIC(3,2) NOT NULL DEFAULT 1.00,
  model           VARCHAR(128),
  created_at      TIMESTAMPTZ  NOT NULL DEFAULT now(),
  updated_at      TIMESTAMPTZ  NOT NULL DEFAULT now(),
  version         INT          NOT NULL DEFAULT 0
);
COMMENT ON TABLE  chat_agent_profile IS '机器人角色卡（系统提示/开场白/音色）';
COMMENT ON COLUMN chat_agent_profile.id IS '主键，雪花 ID';
COMMENT ON COLUMN chat_agent_profile.tenant_id IS '租户 ID';
COMMENT ON COLUMN chat_agent_profile.participant_id IS '关联机器人参与者 ID';
COMMENT ON COLUMN chat_agent_profile.system_prompt IS '角色系统提示';
COMMENT ON COLUMN chat_agent_profile.greeting IS '开场白（可空）';
COMMENT ON COLUMN chat_agent_profile.voice_id IS 'TTS 音色 ID（M0a 预置）';
COMMENT ON COLUMN chat_agent_profile.speech_speed IS 'TTS 语速';
COMMENT ON COLUMN chat_agent_profile.model IS '角色级模型覆盖（可空，M0.0 用全局配置）';
COMMENT ON COLUMN chat_agent_profile.created_at IS '创建时间';
COMMENT ON COLUMN chat_agent_profile.updated_at IS '更新时间';
COMMENT ON COLUMN chat_agent_profile.version IS '乐观锁版本';
CREATE UNIQUE INDEX uk_chat_agent_profile_participant ON chat_agent_profile (tenant_id, participant_id);
COMMENT ON INDEX uk_chat_agent_profile_participant IS '同租户同参与者唯一角色卡';

CREATE TABLE chat_conversation (
  id                    BIGINT       PRIMARY KEY,
  tenant_id             BIGINT       NOT NULL DEFAULT 0,
  owner_user_id         BIGINT       NOT NULL,
  human_participant_id  BIGINT       NOT NULL,
  bot_participant_id    BIGINT       NOT NULL,
  title                 VARCHAR(200) NOT NULL DEFAULT '新会话',
  last_message_seq      BIGINT       NOT NULL DEFAULT 0,
  last_event_seq        BIGINT       NOT NULL DEFAULT 0,
  msg_count             INT          NOT NULL DEFAULT 0,
  last_message_at       TIMESTAMPTZ,
  created_at            TIMESTAMPTZ  NOT NULL DEFAULT now(),
  updated_at            TIMESTAMPTZ  NOT NULL DEFAULT now(),
  deleted               SMALLINT     NOT NULL DEFAULT 0,
  version               INT          NOT NULL DEFAULT 0
);
COMMENT ON TABLE  chat_conversation IS '对话会话头';
COMMENT ON COLUMN chat_conversation.id IS '主键，雪花 ID';
COMMENT ON COLUMN chat_conversation.tenant_id IS '租户 ID';
COMMENT ON COLUMN chat_conversation.owner_user_id IS '会话所属用户 ID';
COMMENT ON COLUMN chat_conversation.human_participant_id IS '真人参与者 ID';
COMMENT ON COLUMN chat_conversation.bot_participant_id IS '机器人参与者 ID';
COMMENT ON COLUMN chat_conversation.title IS '会话标题';
COMMENT ON COLUMN chat_conversation.last_message_seq IS '消息序号游标（会话内单调递增）';
COMMENT ON COLUMN chat_conversation.last_event_seq IS 'durable 事件序号游标';
COMMENT ON COLUMN chat_conversation.msg_count IS '消息条数';
COMMENT ON COLUMN chat_conversation.last_message_at IS '最后一条消息时间';
COMMENT ON COLUMN chat_conversation.created_at IS '创建时间';
COMMENT ON COLUMN chat_conversation.updated_at IS '更新时间';
COMMENT ON COLUMN chat_conversation.deleted IS '逻辑删除：0 正常 / 1 已删除';
COMMENT ON COLUMN chat_conversation.version IS '乐观锁版本';
CREATE INDEX idx_chat_conversation_owner ON chat_conversation (tenant_id, owner_user_id, last_message_at DESC)
  WHERE deleted = 0;
COMMENT ON INDEX idx_chat_conversation_owner IS '按用户列会话（最近优先）';

CREATE TABLE chat_message (
  id                    BIGINT       PRIMARY KEY,
  tenant_id             BIGINT       NOT NULL DEFAULT 0,
  conversation_id       BIGINT       NOT NULL,
  seq                   BIGINT       NOT NULL,
  sender_participant_id BIGINT       NOT NULL,
  role                  VARCHAR(16)  NOT NULL,
  content               TEXT         NOT NULL DEFAULT '',
  status                VARCHAR(16)  NOT NULL DEFAULT 'completed',
  model                 VARCHAR(128),
  prompt_tokens         INT,
  completion_tokens     INT,
  latency_ms            BIGINT,
  success               BOOLEAN      NOT NULL DEFAULT true,
  error_message         VARCHAR(512),
  created_at            TIMESTAMPTZ  NOT NULL DEFAULT now(),
  deleted               SMALLINT     NOT NULL DEFAULT 0,
  version               INT          NOT NULL DEFAULT 0
);
COMMENT ON TABLE  chat_message IS '对话消息体';
COMMENT ON COLUMN chat_message.id IS '主键，雪花 ID';
COMMENT ON COLUMN chat_message.tenant_id IS '租户 ID';
COMMENT ON COLUMN chat_message.conversation_id IS '会话 ID';
COMMENT ON COLUMN chat_message.seq IS '会话内消息序号';
COMMENT ON COLUMN chat_message.sender_participant_id IS '发送参与者 ID';
COMMENT ON COLUMN chat_message.role IS '角色：user / assistant / system';
COMMENT ON COLUMN chat_message.content IS '消息文本（Markdown）';
COMMENT ON COLUMN chat_message.status IS '消息状态：streaming / completed / failed';
COMMENT ON COLUMN chat_message.model IS '实际使用模型';
COMMENT ON COLUMN chat_message.prompt_tokens IS '提示 token 数';
COMMENT ON COLUMN chat_message.completion_tokens IS '生成 token 数';
COMMENT ON COLUMN chat_message.latency_ms IS '模型调用耗时（毫秒）';
COMMENT ON COLUMN chat_message.success IS '是否成功';
COMMENT ON COLUMN chat_message.error_message IS '失败原因';
COMMENT ON COLUMN chat_message.created_at IS '创建时间';
COMMENT ON COLUMN chat_message.deleted IS '逻辑删除';
COMMENT ON COLUMN chat_message.version IS '乐观锁版本';
CREATE UNIQUE INDEX uk_chat_message_seq ON chat_message (conversation_id, seq);
COMMENT ON INDEX uk_chat_message_seq IS '会话内消息序号唯一';
CREATE INDEX idx_chat_message_conv ON chat_message (tenant_id, conversation_id, seq);
COMMENT ON INDEX idx_chat_message_conv IS '按会话按序号加载消息';

CREATE TABLE chat_turn (
  id                    BIGINT       PRIMARY KEY,
  tenant_id             BIGINT       NOT NULL DEFAULT 0,
  conversation_id       BIGINT       NOT NULL,
  user_message_id       BIGINT       NOT NULL,
  assistant_message_id  BIGINT,
  status                VARCHAR(32)  NOT NULL,
  stage                 VARCHAR(32),
  attempt               INT          NOT NULL DEFAULT 0,
  client_msg_id         VARCHAR(64),
  error_code            VARCHAR(64),
  error_message         VARCHAR(512),
  created_at            TIMESTAMPTZ  NOT NULL DEFAULT now(),
  started_at            TIMESTAMPTZ,
  finished_at           TIMESTAMPTZ,
  updated_at            TIMESTAMPTZ  NOT NULL DEFAULT now(),
  version               INT          NOT NULL DEFAULT 0
);
COMMENT ON TABLE  chat_turn IS '对话轮次编排状态';
COMMENT ON COLUMN chat_turn.id IS '主键，雪花 ID';
COMMENT ON COLUMN chat_turn.tenant_id IS '租户 ID';
COMMENT ON COLUMN chat_turn.conversation_id IS '会话 ID';
COMMENT ON COLUMN chat_turn.user_message_id IS '用户消息 ID';
COMMENT ON COLUMN chat_turn.assistant_message_id IS '助手消息 ID（可空）';
COMMENT ON COLUMN chat_turn.status IS '状态：accepted / running / completed / failed / cancelled';
COMMENT ON COLUMN chat_turn.stage IS '阶段：llm（M0.0）';
COMMENT ON COLUMN chat_turn.attempt IS '尝试次数';
COMMENT ON COLUMN chat_turn.client_msg_id IS '客户端幂等 ID';
COMMENT ON COLUMN chat_turn.error_code IS '失败错误码';
COMMENT ON COLUMN chat_turn.error_message IS '失败原因';
COMMENT ON COLUMN chat_turn.created_at IS '创建时间';
COMMENT ON COLUMN chat_turn.started_at IS '开始时间';
COMMENT ON COLUMN chat_turn.finished_at IS '结束时间';
COMMENT ON COLUMN chat_turn.updated_at IS '更新时间';
COMMENT ON COLUMN chat_turn.version IS '乐观锁版本';
CREATE UNIQUE INDEX uk_chat_turn_client_msg ON chat_turn (conversation_id, client_msg_id)
  WHERE client_msg_id IS NOT NULL;
COMMENT ON INDEX uk_chat_turn_client_msg IS '会话内客户端消息幂等';
CREATE INDEX idx_chat_turn_active ON chat_turn (tenant_id, conversation_id, status);
COMMENT ON INDEX idx_chat_turn_active IS '查询会话活跃 turn';

CREATE TABLE chat_turn_event (
  id               BIGINT       PRIMARY KEY,
  tenant_id        BIGINT       NOT NULL DEFAULT 0,
  conversation_id  BIGINT       NOT NULL,
  turn_id          BIGINT,
  seq              BIGINT       NOT NULL,
  type             VARCHAR(64)  NOT NULL,
  stage            VARCHAR(32),
  message_id       BIGINT,
  payload_json     JSONB,
  created_at       TIMESTAMPTZ  NOT NULL DEFAULT now()
);
COMMENT ON TABLE  chat_turn_event IS '对话 durable 事件（SSE 重放/审计）';
COMMENT ON COLUMN chat_turn_event.id IS '主键，雪花 ID';
COMMENT ON COLUMN chat_turn_event.tenant_id IS '租户 ID';
COMMENT ON COLUMN chat_turn_event.conversation_id IS '会话 ID';
COMMENT ON COLUMN chat_turn_event.turn_id IS '轮次 ID（可空）';
COMMENT ON COLUMN chat_turn_event.seq IS '会话内事件序号';
COMMENT ON COLUMN chat_turn_event.type IS '事件类型';
COMMENT ON COLUMN chat_turn_event.stage IS '阶段';
COMMENT ON COLUMN chat_turn_event.message_id IS '关联消息 ID（可空）';
COMMENT ON COLUMN chat_turn_event.payload_json IS '事件负载（不含敏感内容）';
COMMENT ON COLUMN chat_turn_event.created_at IS '创建时间';
CREATE UNIQUE INDEX uk_chat_turn_event_seq ON chat_turn_event (conversation_id, seq);
COMMENT ON INDEX uk_chat_turn_event_seq IS '会话内事件序号唯一';
CREATE INDEX idx_chat_turn_event_conv ON chat_turn_event (tenant_id, conversation_id, seq);
COMMENT ON INDEX idx_chat_turn_event_conv IS '按会话按序号重放事件';
