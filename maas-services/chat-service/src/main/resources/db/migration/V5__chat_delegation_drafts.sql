-- AI-MaaS - AI Model as a Service Platform
-- Copyright (c) 2026 清如许 <solomonxu@163.com>
-- SPDX-License-Identifier: Apache-2.0
--
-- V5：AI 代写草稿（M0b.2）

ALTER TABLE chat_message ADD COLUMN delivery_status VARCHAR(16) NOT NULL DEFAULT 'sent';
ALTER TABLE chat_message ADD COLUMN generated_by VARCHAR(16) NOT NULL DEFAULT 'HUMAN';
ALTER TABLE chat_message ADD COLUMN approved_by BIGINT;
ALTER TABLE chat_message ADD COLUMN approved_at TIMESTAMPTZ;
ALTER TABLE chat_message ADD COLUMN draft_expires_at TIMESTAMPTZ;
ALTER TABLE chat_message ADD COLUMN draft_style VARCHAR(16);
COMMENT ON COLUMN chat_message.delivery_status IS '投递状态：sent / draft / discarded';
COMMENT ON COLUMN chat_message.generated_by IS '生成者：HUMAN / AI';
COMMENT ON COLUMN chat_message.approved_by IS '草稿确认人';
COMMENT ON COLUMN chat_message.approved_at IS '草稿确认时间';
COMMENT ON COLUMN chat_message.draft_expires_at IS '草稿过期时间';
COMMENT ON COLUMN chat_message.draft_style IS '代写风格：CONCISE / FORMAL / CASUAL';
CREATE INDEX idx_chat_message_draft ON chat_message (tenant_id, conversation_id, delivery_status, draft_expires_at);
COMMENT ON INDEX idx_chat_message_draft IS '草稿查询/过期清理';

CREATE TABLE chat_draft_audit (
  id              BIGINT       PRIMARY KEY,
  tenant_id       BIGINT       NOT NULL,
  conversation_id BIGINT       NOT NULL,
  message_id      BIGINT,
  actor           VARCHAR(128),
  action          VARCHAR(64)  NOT NULL,
  detail_json     JSONB,
  created_at      TIMESTAMPTZ  NOT NULL DEFAULT now()
);
COMMENT ON TABLE  chat_draft_audit IS 'AI 代写草稿审计';
COMMENT ON COLUMN chat_draft_audit.id IS '主键，雪花 ID';
COMMENT ON COLUMN chat_draft_audit.tenant_id IS '租户 ID';
COMMENT ON COLUMN chat_draft_audit.conversation_id IS '会话 ID';
COMMENT ON COLUMN chat_draft_audit.message_id IS '草稿消息 ID';
COMMENT ON COLUMN chat_draft_audit.actor IS '操作人';
COMMENT ON COLUMN chat_draft_audit.action IS '动作：create/update/send/discard/expire';
COMMENT ON COLUMN chat_draft_audit.detail_json IS '详情（不含正文）';
COMMENT ON COLUMN chat_draft_audit.created_at IS '创建时间';
CREATE INDEX idx_chat_draft_audit_conv ON chat_draft_audit (tenant_id, conversation_id, created_at DESC);
COMMENT ON INDEX idx_chat_draft_audit_conv IS '按会话审计时间线';
