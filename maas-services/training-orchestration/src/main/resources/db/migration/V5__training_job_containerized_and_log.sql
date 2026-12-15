-- 作业容器化标记 + 运行日志持久化（P3 增强）
ALTER TABLE training_job ADD COLUMN IF NOT EXISTS containerized BOOLEAN NOT NULL DEFAULT FALSE;
COMMENT ON COLUMN training_job.containerized IS '是否容器化执行（node-agent 编排）';

CREATE TABLE IF NOT EXISTS training_job_log (
    id         BIGINT PRIMARY KEY,
    tenant_id  BIGINT NOT NULL,
    job_id     BIGINT NOT NULL,
    ts         TIMESTAMPTZ NOT NULL DEFAULT now(),
    level      VARCHAR(16),
    message    TEXT
);
CREATE INDEX IF NOT EXISTS idx_training_job_log_job ON training_job_log (tenant_id, job_id, id);
COMMENT ON TABLE training_job_log IS '训练作业运行日志（持久化，供终态/重启后查看）';
COMMENT ON COLUMN training_job_log.job_id IS '训练任务 ID';
