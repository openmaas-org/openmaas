-- GPU 交互任务 demand：只表达“当前有交互请求等待/占用 GPU”的软 QoS 信号。
CREATE TABLE gpu_qos_demand (
  id           BIGINT PRIMARY KEY,
  tenant_id    BIGINT       NOT NULL DEFAULT 0,
  task_id      VARCHAR(160) NOT NULL,
  runtime_type VARCHAR(64)  NOT NULL,
  worker_id    VARCHAR(128) NOT NULL,
  qos_class    VARCHAR(16)  NOT NULL DEFAULT 'INTERACTIVE',
  expires_at   TIMESTAMPTZ  NOT NULL,
  created_at   TIMESTAMPTZ  NOT NULL DEFAULT now(),
  updated_at   TIMESTAMPTZ  NOT NULL DEFAULT now()
);
CREATE UNIQUE INDEX uk_gpu_qos_task ON gpu_qos_demand (tenant_id, task_id);
CREATE INDEX idx_gpu_qos_expires ON gpu_qos_demand (expires_at);
COMMENT ON TABLE gpu_qos_demand IS 'GPU 交互任务软 QoS 需求（不替代显存租约）';
COMMENT ON COLUMN gpu_qos_demand.qos_class IS 'QoS 类型：INTERACTIVE/BATCH';
COMMENT ON COLUMN gpu_qos_demand.expires_at IS '需求过期时间，需心跳续期';
