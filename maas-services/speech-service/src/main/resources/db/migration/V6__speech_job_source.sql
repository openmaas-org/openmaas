-- AI-MaaS - AI Model as a Service Platform
-- Copyright (c) 2026 清如许 <solomonxu@163.com>
-- SPDX-License-Identifier: Apache-2.0
--
-- V6：区分语音中心与对话调用，历史只展示语音中心任务

ALTER TABLE speech_job ADD COLUMN source VARCHAR(32) NOT NULL DEFAULT 'center';
COMMENT ON COLUMN speech_job.source IS '调用来源：center（语音中心）/ chat（元境对话）';

CREATE INDEX idx_speech_job_center_history
  ON speech_job (tenant_id, user_id, created_at DESC)
  WHERE deleted = 0 AND source = 'center';
COMMENT ON INDEX idx_speech_job_center_history IS '语音中心历史（按用户）';
