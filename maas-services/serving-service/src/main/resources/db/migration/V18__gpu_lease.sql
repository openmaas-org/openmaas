-- GPU 轻量治理：准入租约（增量 A）
CREATE TABLE gpu_lease (
  id              BIGINT       PRIMARY KEY,
  tenant_id       BIGINT       NOT NULL DEFAULT 0,
  task_id         VARCHAR(128) NOT NULL,
  worker_id       VARCHAR(128) NOT NULL,
  runtime_type    VARCHAR(64)  NOT NULL,
  node_id         VARCHAR(64)  NOT NULL,
  device_index    INT          NOT NULL,
  required_mb     BIGINT       NOT NULL,
  priority        INT          NOT NULL DEFAULT 50,
  state           VARCHAR(16)  NOT NULL DEFAULT 'RESERVED',
  fencing_token   VARCHAR(64)  NOT NULL,
  expires_at      TIMESTAMPTZ  NOT NULL,
  heartbeat_at    TIMESTAMPTZ  NOT NULL DEFAULT now(),
  created_at      TIMESTAMPTZ  NOT NULL DEFAULT now(),
  updated_at      TIMESTAMPTZ  NOT NULL DEFAULT now(),
  released_at     TIMESTAMPTZ,
  reason          VARCHAR(256)
);

COMMENT ON TABLE  gpu_lease IS 'GPU 准入租约；active lease 为显存预算事实源';
COMMENT ON COLUMN gpu_lease.id IS '主键，雪花 ID';
COMMENT ON COLUMN gpu_lease.tenant_id IS '租户 ID';
COMMENT ON COLUMN gpu_lease.task_id IS '任务/请求 ID';
COMMENT ON COLUMN gpu_lease.worker_id IS '运行时 worker ID';
COMMENT ON COLUMN gpu_lease.runtime_type IS '运行时类型，如 imagegen-worker';
COMMENT ON COLUMN gpu_lease.node_id IS '节点 ID';
COMMENT ON COLUMN gpu_lease.device_index IS 'GPU 卡序号';
COMMENT ON COLUMN gpu_lease.required_mb IS '准入预算（MiB）';
COMMENT ON COLUMN gpu_lease.priority IS '优先级，数值越大越优先';
COMMENT ON COLUMN gpu_lease.state IS '状态：RESERVED / RELEASED / EXPIRED';
COMMENT ON COLUMN gpu_lease.fencing_token IS '租约 fencing token';
COMMENT ON COLUMN gpu_lease.expires_at IS '租约过期时间';
COMMENT ON COLUMN gpu_lease.heartbeat_at IS '最近心跳时间';
COMMENT ON COLUMN gpu_lease.created_at IS '创建时间';
COMMENT ON COLUMN gpu_lease.updated_at IS '更新时间';
COMMENT ON COLUMN gpu_lease.released_at IS '释放时间';
COMMENT ON COLUMN gpu_lease.reason IS '释放/过期原因';

CREATE UNIQUE INDEX uk_gpu_lease_task_active ON gpu_lease (task_id) WHERE state = 'RESERVED';
CREATE INDEX idx_gpu_lease_active ON gpu_lease (state, expires_at);
CREATE INDEX idx_gpu_lease_device ON gpu_lease (node_id, device_index, state);
