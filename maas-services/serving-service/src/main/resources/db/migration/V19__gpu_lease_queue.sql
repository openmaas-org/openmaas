-- GPU 队列与老化：Phase B
ALTER TABLE gpu_lease ADD COLUMN queued_at TIMESTAMPTZ;
ALTER TABLE gpu_lease ADD COLUMN max_wait_ms BIGINT NOT NULL DEFAULT 0;
ALTER TABLE gpu_lease ADD COLUMN ttl_seconds INT NOT NULL DEFAULT 900;
COMMENT ON COLUMN gpu_lease.queued_at IS '进入队列时间；非队列为空';
COMMENT ON COLUMN gpu_lease.max_wait_ms IS '最大排队等待毫秒；0=不排队';
COMMENT ON COLUMN gpu_lease.ttl_seconds IS '租约 TTL 秒；晋升为 RESERVED 时使用';
COMMENT ON COLUMN gpu_lease.state IS '状态：QUEUED / RESERVED / RELEASED / EXPIRED / CANCELLED';

DROP INDEX uk_gpu_lease_task_active;
CREATE UNIQUE INDEX uk_gpu_lease_task_active ON gpu_lease (task_id)
  WHERE state IN ('QUEUED', 'RESERVED');
CREATE INDEX idx_gpu_lease_queue ON gpu_lease (state, priority DESC, queued_at)
  WHERE state = 'QUEUED';
