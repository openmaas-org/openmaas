-- AI-MaaS - AI Model as a Service Platform
-- Copyright (c) 2026 清如许 <solomonxu@163.com>
-- SPDX-License-Identifier: Apache-2.0
--
-- V10：元境账号级语音偏好

CREATE TABLE chat_user_preference (
  id                       BIGINT       PRIMARY KEY,
  tenant_id                BIGINT       NOT NULL DEFAULT 0,
  user_id                  BIGINT       NOT NULL,
  auto_play_voice_self     BOOLEAN      NOT NULL DEFAULT false,
  auto_play_voice_peer     BOOLEAN      NOT NULL DEFAULT true,
  auto_read_text_self      BOOLEAN      NOT NULL DEFAULT false,
  auto_read_text_peer      BOOLEAN      NOT NULL DEFAULT false,
  allow_download           BOOLEAN      NOT NULL DEFAULT false,
  tts_voice_id             VARCHAR(64)  NOT NULL DEFAULT 'zf_001',
  tts_speed                NUMERIC(3,2) NOT NULL DEFAULT 1.00,
  tts_language             VARCHAR(16)  NOT NULL DEFAULT 'zh-CN',
  translate_target         VARCHAR(16),
  created_at               TIMESTAMPTZ  NOT NULL DEFAULT now(),
  updated_at               TIMESTAMPTZ  NOT NULL DEFAULT now(),
  version                  INT          NOT NULL DEFAULT 0
);
COMMENT ON TABLE  chat_user_preference IS '元境账号级语音偏好';
COMMENT ON COLUMN chat_user_preference.id IS '主键，雪花 ID';
COMMENT ON COLUMN chat_user_preference.tenant_id IS '租户 ID';
COMMENT ON COLUMN chat_user_preference.user_id IS '用户 ID';
COMMENT ON COLUMN chat_user_preference.auto_play_voice_self IS '自动播放自己发送的语音';
COMMENT ON COLUMN chat_user_preference.auto_play_voice_peer IS '自动播放对方语音';
COMMENT ON COLUMN chat_user_preference.auto_read_text_self IS '自动朗读自己发送的文字';
COMMENT ON COLUMN chat_user_preference.auto_read_text_peer IS '自动朗读对方文字';
COMMENT ON COLUMN chat_user_preference.allow_download IS '允许显示语音下载入口（默认关闭）';
COMMENT ON COLUMN chat_user_preference.tts_voice_id IS '朗读音色';
COMMENT ON COLUMN chat_user_preference.tts_speed IS '朗读语速';
COMMENT ON COLUMN chat_user_preference.tts_language IS '语音语言';
COMMENT ON COLUMN chat_user_preference.translate_target IS '翻译目标语言预留字段';
CREATE UNIQUE INDEX uk_chat_user_preference_user
  ON chat_user_preference (tenant_id, user_id);
COMMENT ON INDEX uk_chat_user_preference_user IS '每租户每用户一条偏好';
