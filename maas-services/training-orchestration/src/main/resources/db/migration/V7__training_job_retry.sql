-- 训练任务重试与恢复（ADR-0009 P2）：重试计数/上限、自动重试开关、检查点、心跳截止
ALTER TABLE training_job ADD COLUMN IF NOT EXISTS retry_count INTEGER NOT NULL DEFAULT 0;
ALTER TABLE training_job ADD COLUMN IF NOT EXISTS max_retries INTEGER NOT NULL DEFAULT 3;
ALTER TABLE training_job ADD COLUMN IF NOT EXISTS auto_retry BOOLEAN NOT NULL DEFAULT TRUE;
ALTER TABLE training_job ADD COLUMN IF NOT EXISTS checkpoint_path VARCHAR(512);
ALTER TABLE training_job ADD COLUMN IF NOT EXISTS heartbeat_deadline TIMESTAMPTZ;
COMMENT ON COLUMN training_job.retry_count IS '已重试次数（attempt）';
COMMENT ON COLUMN training_job.max_retries IS '最大重试次数（默认 3）';
COMMENT ON COLUMN training_job.auto_retry IS '是否自动重试（默认 true）';
COMMENT ON COLUMN training_job.checkpoint_path IS '最近可用检查点（同节点续跑）';
COMMENT ON COLUMN training_job.heartbeat_deadline IS '静默超时截止（事件刷新，P4 使用）';
