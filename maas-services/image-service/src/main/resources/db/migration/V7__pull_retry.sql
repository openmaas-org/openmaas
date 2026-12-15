-- P7.1：拉取重试与退避
ALTER TABLE image_pull_task ADD COLUMN IF NOT EXISTS retry_after  TIMESTAMPTZ;
ALTER TABLE image_pull_task ADD COLUMN IF NOT EXISTS max_attempts INTEGER NOT NULL DEFAULT 2;
COMMENT ON COLUMN image_pull_task.retry_after IS '下次可执行时间（退避）';
COMMENT ON COLUMN image_pull_task.max_attempts IS '最大尝试次数';
