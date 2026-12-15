-- AI-MaaS - AI Model as a Service Platform
-- Copyright (c) 2026 清如许 <solomonxu@163.com>
-- SPDX-License-Identifier: Apache-2.0
--
-- V8：真人语音播放回执（会话级游标）

ALTER TABLE chat_conversation ADD COLUMN owner_voice_played_seq BIGINT NOT NULL DEFAULT 0;
ALTER TABLE chat_conversation ADD COLUMN peer_voice_played_seq BIGINT NOT NULL DEFAULT 0;
COMMENT ON COLUMN chat_conversation.owner_voice_played_seq IS '创建者最后播放的语音消息序号';
COMMENT ON COLUMN chat_conversation.peer_voice_played_seq IS '对端最后播放的语音消息序号';
