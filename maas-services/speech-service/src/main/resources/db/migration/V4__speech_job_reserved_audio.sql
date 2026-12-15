-- =============================================================
-- V4__speech_job_reserved_audio.sql
-- 用途：提交时预占音频秒数，终态按实际结算/退款
-- =============================================================

ALTER TABLE speech_job
  ADD COLUMN IF NOT EXISTS reserved_audio_seconds INTEGER NOT NULL DEFAULT 0;

COMMENT ON COLUMN speech_job.reserved_audio_seconds IS '提交时预占的音频秒数；终态结算后保留用于审计';
