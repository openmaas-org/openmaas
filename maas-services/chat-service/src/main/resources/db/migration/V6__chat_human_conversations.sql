-- AI-MaaS - AI Model as a Service Platform
-- Copyright (c) 2026 清如许 <solomonxu@163.com>
-- SPDX-License-Identifier: Apache-2.0
--
-- V6：M1a 真人-真人文本会话、未读/已读

ALTER TABLE chat_conversation ADD COLUMN kind VARCHAR(16) NOT NULL DEFAULT 'BOT';
ALTER TABLE chat_conversation ADD COLUMN peer_user_id BIGINT;
ALTER TABLE chat_conversation ADD COLUMN peer_participant_id BIGINT;
ALTER TABLE chat_conversation ALTER COLUMN bot_participant_id DROP NOT NULL;
ALTER TABLE chat_conversation ADD COLUMN owner_last_read_seq BIGINT NOT NULL DEFAULT 0;
ALTER TABLE chat_conversation ADD COLUMN peer_last_read_seq BIGINT NOT NULL DEFAULT 0;
ALTER TABLE chat_conversation ADD COLUMN owner_last_read_at TIMESTAMPTZ;
ALTER TABLE chat_conversation ADD COLUMN peer_last_read_at TIMESTAMPTZ;
COMMENT ON COLUMN chat_conversation.kind IS '会话类型：BOT / HUMAN';
COMMENT ON COLUMN chat_conversation.peer_user_id IS '真人会话对端用户 ID';
COMMENT ON COLUMN chat_conversation.peer_participant_id IS '真人会话对端参与者 ID';
COMMENT ON COLUMN chat_conversation.owner_last_read_seq IS '创建者最后已读消息序号';
COMMENT ON COLUMN chat_conversation.peer_last_read_seq IS '对端最后已读消息序号';
COMMENT ON COLUMN chat_conversation.owner_last_read_at IS '创建者最后已读时间';
COMMENT ON COLUMN chat_conversation.peer_last_read_at IS '对端最后已读时间';
CREATE INDEX idx_chat_conversation_peer ON chat_conversation (tenant_id, peer_user_id, last_message_at DESC)
  WHERE deleted = 0;
COMMENT ON INDEX idx_chat_conversation_peer IS '按对端用户列真人会话';
