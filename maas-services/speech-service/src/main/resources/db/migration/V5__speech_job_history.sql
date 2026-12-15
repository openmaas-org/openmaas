-- AI-MaaS - AI Model as a Service Platform
-- Copyright (c) 2026 清如许 <solomonxu@163.com>
-- SPDX-License-Identifier: Apache-2.0
--
-- V5：语音中心历史、TTS 原文加密、逻辑删除

ALTER TABLE speech_job ADD COLUMN tts_text_cipher TEXT;
ALTER TABLE speech_job ADD COLUMN deleted SMALLINT NOT NULL DEFAULT 0;
COMMENT ON COLUMN speech_job.tts_text_cipher IS 'TTS 原文 AES-GCM 密文；仅历史展示/再次编辑，缺失密钥时为空';
COMMENT ON COLUMN speech_job.deleted IS '逻辑删除：0 正常 / 1 已删除';

CREATE INDEX idx_speech_job_history
  ON speech_job (tenant_id, user_id, created_at DESC)
  WHERE deleted = 0;
COMMENT ON INDEX idx_speech_job_history IS '语音中心按用户历史列表';
