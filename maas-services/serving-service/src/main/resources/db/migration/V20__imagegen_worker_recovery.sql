-- =============================================================
-- V20__imagegen_worker_recovery.sql
-- 用途：imagegen worker 重启后的任务恢复、恢复顺序与租约隔离
-- =============================================================

ALTER TABLE imagegen_task
  ADD COLUMN recovery_count INT NOT NULL DEFAULT 0,
  ADD COLUMN recovery_priority INT NOT NULL DEFAULT 0,
  ADD COLUMN worker_boot_id VARCHAR(64),
  ADD COLUMN lease_token VARCHAR(64);

COMMENT ON COLUMN imagegen_task.recovery_count IS 'worker 重启/租约回收触发的自动恢复次数';
COMMENT ON COLUMN imagegen_task.recovery_priority IS '恢复任务调度优先级；高于普通 queued 任务，仍保留业务 priority';
COMMENT ON COLUMN imagegen_task.worker_boot_id IS '持有租约的 worker 进程启动标识，用于拒绝旧进程结果';
COMMENT ON COLUMN imagegen_task.lease_token IS '本次领取的租约令牌，worker 结果必须回传';

CREATE INDEX idx_imagegen_task_recovery_queue
  ON imagegen_task (status, priority DESC, recovery_priority DESC, created_at ASC)
  WHERE status = 'queued';
COMMENT ON INDEX idx_imagegen_task_recovery_queue IS 'queued 队列出队：恢复任务优先，普通任务按原创建时间';
