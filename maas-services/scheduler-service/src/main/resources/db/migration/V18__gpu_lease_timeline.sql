-- GPU 租约闭环：事件关联字段与查询索引
ALTER TABLE gpu_event ADD COLUMN IF NOT EXISTS correlation_id VARCHAR(128);
ALTER TABLE gpu_event ADD COLUMN IF NOT EXISTS lease_id       BIGINT;
ALTER TABLE gpu_event ADD COLUMN IF NOT EXISTS task_id        VARCHAR(128);
ALTER TABLE gpu_event ADD COLUMN IF NOT EXISTS worker_id      VARCHAR(128);
ALTER TABLE gpu_event ADD COLUMN IF NOT EXISTS phase          VARCHAR(32);
ALTER TABLE gpu_event ADD COLUMN IF NOT EXISTS source         VARCHAR(16) NOT NULL DEFAULT 'scheduler';

CREATE INDEX IF NOT EXISTS idx_gpu_event_correlation
  ON gpu_event (tenant_id, correlation_id, created_at DESC);
CREATE INDEX IF NOT EXISTS idx_gpu_event_lease
  ON gpu_event (tenant_id, lease_id, created_at DESC);
CREATE INDEX IF NOT EXISTS idx_gpu_event_task
  ON gpu_event (tenant_id, task_id, created_at DESC);

COMMENT ON COLUMN gpu_event.correlation_id IS '一次 GPU 占用生命周期关联 ID（通常为 taskId）';
COMMENT ON COLUMN gpu_event.lease_id IS '关联 gpu_lease.id';
COMMENT ON COLUMN gpu_event.task_id IS '任务/端点 ID';
COMMENT ON COLUMN gpu_event.worker_id IS '运行 worker';
COMMENT ON COLUMN gpu_event.phase IS '生命周期阶段：requested/queued/reserved/load_started/loaded/release_requested/released/orphaned/acked';
COMMENT ON COLUMN gpu_event.source IS '事件来源：scheduler/runtime/operator';
