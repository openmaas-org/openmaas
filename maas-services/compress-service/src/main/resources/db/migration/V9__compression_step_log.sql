-- 步骤日志：TASK_LOG 落库，支持 30 天保留、SSE 断点续传与失败快照。
CREATE TABLE IF NOT EXISTS compression_step_log (
  id BIGINT PRIMARY KEY,
  tenant_id BIGINT NOT NULL,
  plan_id BIGINT NOT NULL,
  run_id BIGINT NOT NULL,
  step_run_id BIGINT NOT NULL,
  seq BIGINT,
  level VARCHAR(16) NOT NULL,
  message TEXT NOT NULL,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
COMMENT ON TABLE compression_step_log IS '压缩步骤运行日志（脱敏后）';
COMMENT ON COLUMN compression_step_log.seq IS '运行时上报序号；为空时按 id 排序';
CREATE INDEX IF NOT EXISTS idx_step_log_run
  ON compression_step_log (tenant_id, step_run_id, id);
CREATE INDEX IF NOT EXISTS idx_step_log_created
  ON compression_step_log (created_at);
