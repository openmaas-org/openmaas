-- =============================================================
-- V2__speech_job_user_id_text.sql
-- 用途：JWT subject / X-User-Id 为字符串（用户名），user_id 改 VARCHAR
-- =============================================================

ALTER TABLE speech_job
  ALTER COLUMN user_id TYPE VARCHAR(64) USING user_id::text;

COMMENT ON COLUMN speech_job.user_id IS '调用用户 ID（JWT subject/X-User-Id，字符串）';
