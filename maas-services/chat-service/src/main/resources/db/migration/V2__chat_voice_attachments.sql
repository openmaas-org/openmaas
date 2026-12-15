-- AI-MaaS - AI Model as a Service Platform
-- Copyright (c) 2026 清如许 <solomonxu@163.com>
-- SPDX-License-Identifier: Apache-2.0
--
-- V2：M0a 语音附件与 turn 输入类型

ALTER TABLE chat_turn ADD COLUMN input_type VARCHAR(16) NOT NULL DEFAULT 'text';
ALTER TABLE chat_turn ADD COLUMN voice_reply BOOLEAN NOT NULL DEFAULT false;
COMMENT ON COLUMN chat_turn.input_type IS '输入类型：text / voice';
COMMENT ON COLUMN chat_turn.voice_reply IS '是否请求语音回复';

CREATE TABLE chat_attachment (
  id              BIGINT       PRIMARY KEY,
  tenant_id       BIGINT       NOT NULL DEFAULT 0,
  conversation_id BIGINT       NOT NULL,
  message_id      BIGINT,
  kind            VARCHAR(32)  NOT NULL,
  segment_index   INT          NOT NULL DEFAULT 0,
  bucket          VARCHAR(128) NOT NULL,
  object_key      VARCHAR(1024) NOT NULL,
  content_type    VARCHAR(128),
  bytes           BIGINT,
  sha256          VARCHAR(64),
  expires_at      TIMESTAMPTZ,
  created_at      TIMESTAMPTZ  NOT NULL DEFAULT now()
);
COMMENT ON TABLE  chat_attachment IS '对话附件（原始语音/TTS 音频/图片）';
COMMENT ON COLUMN chat_attachment.id IS '主键，雪花 ID';
COMMENT ON COLUMN chat_attachment.tenant_id IS '租户 ID';
COMMENT ON COLUMN chat_attachment.conversation_id IS '会话 ID';
COMMENT ON COLUMN chat_attachment.message_id IS '关联消息 ID（可空，上传时未落消息）';
COMMENT ON COLUMN chat_attachment.kind IS '类型：AUDIO_ORIGINAL / TTS_AUDIO / IMAGE';
COMMENT ON COLUMN chat_attachment.segment_index IS 'TTS 分段序号（非 TTS 为 0）';
COMMENT ON COLUMN chat_attachment.bucket IS '对象桶';
COMMENT ON COLUMN chat_attachment.object_key IS '对象 key';
COMMENT ON COLUMN chat_attachment.content_type IS '内容类型';
COMMENT ON COLUMN chat_attachment.bytes IS '字节数';
COMMENT ON COLUMN chat_attachment.sha256 IS '内容 sha256';
COMMENT ON COLUMN chat_attachment.expires_at IS '过期时间（可空=随会话保留期）';
COMMENT ON COLUMN chat_attachment.created_at IS '创建时间';
CREATE INDEX idx_chat_attachment_message ON chat_attachment (tenant_id, message_id, segment_index);
COMMENT ON INDEX idx_chat_attachment_message IS '按消息加载附件';
CREATE INDEX idx_chat_attachment_conv ON chat_attachment (tenant_id, conversation_id, created_at);
COMMENT ON INDEX idx_chat_attachment_conv IS '按会话加载附件';
