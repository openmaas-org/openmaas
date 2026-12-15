-- GPU 事件归档：热表保留 90 天，历史事件进入归档表
CREATE TABLE gpu_event_archive (
  id              BIGINT PRIMARY KEY,
  tenant_id       BIGINT       NOT NULL DEFAULT 0,
  type            VARCHAR(32)  NOT NULL,
  allocation_id   BIGINT,
  node_id         VARCHAR(64),
  device_index    INT,
  actor           VARCHAR(64),
  reason          VARCHAR(512),
  detail_json     JSONB,
  created_at      TIMESTAMPTZ  NOT NULL DEFAULT now(),
  correlation_id  VARCHAR(128),
  lease_id        BIGINT,
  task_id         VARCHAR(128),
  worker_id       VARCHAR(128),
  phase           VARCHAR(32),
  source          VARCHAR(16)  NOT NULL DEFAULT 'scheduler'
);
CREATE INDEX idx_gpu_event_archive_time
  ON gpu_event_archive (tenant_id, created_at DESC);
CREATE INDEX idx_gpu_event_archive_lease
  ON gpu_event_archive (tenant_id, lease_id, created_at DESC);
COMMENT ON TABLE gpu_event_archive IS 'GPU 调度/租约事件归档（超过热表保留期）';
COMMENT ON COLUMN gpu_event_archive.correlation_id IS '一次 GPU 占用生命周期关联 ID';
COMMENT ON COLUMN gpu_event_archive.phase IS '生命周期阶段';
