-- GPU 指标 1 分钟聚合（P1）：大范围趋势查询走此表，降低原始表扫描
CREATE TABLE gpu_metric_1m (
  time            TIMESTAMPTZ NOT NULL,
  tenant_id       BIGINT      NOT NULL DEFAULT 0,
  node_id         VARCHAR(64) NOT NULL,
  device_index    INT         NOT NULL,
  avg_util        REAL,
  max_util        REAL,
  avg_mem_used    DOUBLE PRECISION,
  max_mem_used    BIGINT,
  avg_mem_util    REAL,
  avg_temp        REAL,
  max_temp        REAL,
  avg_power       REAL,
  max_power       REAL,
  sample_count    INTEGER     NOT NULL DEFAULT 0,
  updated_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
  PRIMARY KEY (node_id, device_index, time)
);
CREATE INDEX idx_gpu_metric_1m_node_dev_time ON gpu_metric_1m (node_id, device_index, time DESC);

COMMENT ON TABLE gpu_metric_1m IS 'GPU 指标 1 分钟聚合（由定时任务从 gpu_metric 汇总，幂等可重算）';
COMMENT ON COLUMN gpu_metric_1m.time IS '分钟桶（date_trunc minute）';
COMMENT ON COLUMN gpu_metric_1m.sample_count IS '桶内原始样本数';
