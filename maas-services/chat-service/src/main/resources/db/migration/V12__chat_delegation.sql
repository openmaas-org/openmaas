-- AI-MaaS - AI Model as a Service Platform
-- Copyright (c) 2026 清如许 <solomonxu@163.com>
-- SPDX-License-Identifier: Apache-2.0
--
-- V12：真人会话 AI 托管授权与代答消息快照

CREATE TABLE chat_delegation (
  id                       BIGINT       PRIMARY KEY,
  tenant_id                BIGINT       NOT NULL DEFAULT 0,
  conversation_id          BIGINT       NOT NULL,
  delegator_user_id        BIGINT       NOT NULL,
  delegator_participant_id BIGINT       NOT NULL,
  mode                     VARCHAR(16)  NOT NULL DEFAULT 'AUTO',
  status                   VARCHAR(16)  NOT NULL DEFAULT 'ACTIVE',
  max_turns                INT          NOT NULL DEFAULT 5,
  used_turns               INT          NOT NULL DEFAULT 0,
  expires_at               TIMESTAMPTZ  NOT NULL,
  started_at               TIMESTAMPTZ  NOT NULL DEFAULT now(),
  ended_at                 TIMESTAMPTZ,
  last_error               VARCHAR(512),
  created_at               TIMESTAMPTZ  NOT NULL DEFAULT now(),
  updated_at               TIMESTAMPTZ  NOT NULL DEFAULT now(),
  version                  INT          NOT NULL DEFAULT 0
);
COMMENT ON TABLE  chat_delegation IS '真人会话 AI 托管授权';
COMMENT ON COLUMN chat_delegation.id IS '主键，雪花 ID';
COMMENT ON COLUMN chat_delegation.tenant_id IS '租户 ID';
COMMENT ON COLUMN chat_delegation.conversation_id IS '会话 ID';
COMMENT ON COLUMN chat_delegation.delegator_user_id IS '委托人用户 ID';
COMMENT ON COLUMN chat_delegation.delegator_participant_id IS '委托人参与者 ID（代答消息发送者）';
COMMENT ON COLUMN chat_delegation.mode IS '模式：AUTO / SUGGEST（本阶段只实现 AUTO）';
COMMENT ON COLUMN chat_delegation.status IS '状态：ACTIVE / EXPIRED / REVOKED / EXHAUSTED / FAILED';
COMMENT ON COLUMN chat_delegation.max_turns IS '最大代答轮次';
COMMENT ON COLUMN chat_delegation.used_turns IS '已代答轮次';
COMMENT ON COLUMN chat_delegation.expires_at IS '授权到期时间';
COMMENT ON COLUMN chat_delegation.started_at IS '开始时间';
COMMENT ON COLUMN chat_delegation.ended_at IS '结束时间';
COMMENT ON COLUMN chat_delegation.last_error IS '最近失败摘要';
CREATE UNIQUE INDEX uk_chat_delegation_active
  ON chat_delegation (conversation_id)
  WHERE status = 'ACTIVE';
COMMENT ON INDEX uk_chat_delegation_active IS '同一会话最多一个活跃托管';
CREATE INDEX idx_chat_delegation_expiry
  ON chat_delegation (status, expires_at);
COMMENT ON INDEX idx_chat_delegation_expiry IS '托管到期清理';

ALTER TABLE chat_message ADD COLUMN delegation_id BIGINT;
ALTER TABLE chat_message ADD COLUMN delegation_version INT;
ALTER TABLE chat_message ADD COLUMN approval_mode VARCHAR(16);
COMMENT ON COLUMN chat_message.delegation_id IS '托管 ID（AI 代答消息）';
COMMENT ON COLUMN chat_message.delegation_version IS '托管策略版本快照';
COMMENT ON COLUMN chat_message.approval_mode IS '确认模式：AUTO / MANUAL';
