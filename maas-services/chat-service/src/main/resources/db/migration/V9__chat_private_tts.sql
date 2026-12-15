-- AI-MaaS - AI Model as a Service Platform
-- Copyright (c) 2026 清如许 <solomonxu@163.com>
-- SPDX-License-Identifier: Apache-2.0
--
-- V9：本人私有的手动朗读 TTS 音频附件

ALTER TABLE chat_attachment ADD COLUMN owner_user_id BIGINT;
ALTER TABLE chat_attachment ADD COLUMN tts_voice_id VARCHAR(64);
ALTER TABLE chat_attachment ADD COLUMN tts_speed NUMERIC(3,2);
ALTER TABLE chat_attachment ADD COLUMN tts_text_sha256 VARCHAR(64);
COMMENT ON COLUMN chat_attachment.owner_user_id IS '私有附件所属用户；NULL 表示会话共享（原声/AI TTS/图片）';
COMMENT ON COLUMN chat_attachment.tts_voice_id IS '私有 TTS 音色';
COMMENT ON COLUMN chat_attachment.tts_speed IS '私有 TTS 语速';
COMMENT ON COLUMN chat_attachment.tts_text_sha256 IS '私有 TTS 文本 sha256，用于命中缓存';
CREATE INDEX idx_chat_attachment_private_tts
  ON chat_attachment (tenant_id, message_id, owner_user_id, kind);
COMMENT ON INDEX idx_chat_attachment_private_tts IS '按消息/用户查询私有 TTS 音频';
