-- 作业级静默超时覆盖（运营调优）
ALTER TABLE training_job ADD COLUMN IF NOT EXISTS heartbeat_seconds INTEGER;
COMMENT ON COLUMN training_job.heartbeat_seconds IS '作业级静默超时覆盖（秒，空=按相位策略）';
