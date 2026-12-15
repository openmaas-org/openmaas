-- GPU 租约生命周期：区分预算释放与显存真实归还
ALTER TABLE gpu_lease
  ADD COLUMN lease_type VARCHAR(16) NOT NULL DEFAULT 'TASK',
  ADD COLUMN observed_mb BIGINT,
  ADD COLUMN release_baseline_mb BIGINT,
  ADD COLUMN release_requested_at TIMESTAMPTZ,
  ADD COLUMN last_verified_at TIMESTAMPTZ,
  ADD COLUMN orphaned_at TIMESTAMPTZ,
  ADD COLUMN owner_pid BIGINT,
  ADD COLUMN container_id VARCHAR(128);

COMMENT ON COLUMN gpu_lease.lease_type IS '租约类型：TASK 任务租约 / RESIDENCY 模型驻留租约';
COMMENT ON COLUMN gpu_lease.observed_mb IS 'worker 上报的实际释放显存（MiB）';
COMMENT ON COLUMN gpu_lease.release_baseline_mb IS '释放前设备已用显存（MiB），由心跳/释放请求记录，用于对账';
COMMENT ON COLUMN gpu_lease.release_requested_at IS '释放请求时间';
COMMENT ON COLUMN gpu_lease.last_verified_at IS '最近一次释放验证时间';
COMMENT ON COLUMN gpu_lease.orphaned_at IS '判定为孤儿租约的时间';
COMMENT ON COLUMN gpu_lease.owner_pid IS '租约归属进程 PID（可空）';
COMMENT ON COLUMN gpu_lease.container_id IS '租约归属容器 ID（可空）';
COMMENT ON COLUMN gpu_lease.state IS '状态：QUEUED / RESERVED / RUNNING / RELEASING / RELEASED / ORPHANED / EXPIRED / CANCELLED';

-- RELEASING 期间仍禁止同一 task 重复申请，避免释放中对账与新租约并发。
DROP INDEX IF EXISTS uk_gpu_lease_task_active;
CREATE UNIQUE INDEX uk_gpu_lease_task_active ON gpu_lease (task_id)
  WHERE state IN ('QUEUED', 'RESERVED', 'RUNNING', 'RELEASING');

CREATE INDEX idx_gpu_lease_releasing ON gpu_lease (release_requested_at)
  WHERE state = 'RELEASING';
