-- GPU 监控历史时序表（按天分区；分区由应用定时维护，见 GpuMetricPartitionService）
CREATE TABLE gpu_metric (
  time                TIMESTAMPTZ  NOT NULL,
  tenant_id           BIGINT       NOT NULL DEFAULT 0,
  node_id             VARCHAR(64)  NOT NULL,
  device_index        INT          NOT NULL,
  gpu_uuid            VARCHAR(64),
  vram_used_bytes     BIGINT,
  memory_utilization  REAL,
  util_percent        INTEGER,
  temp_c              INTEGER,
  power_w             INTEGER,
  fan_speed_pct       REAL,
  pcie_link_gen       SMALLINT,
  pcie_link_width     SMALLINT,
  xid_error_count     BIGINT,
  health              VARCHAR(16),
  quality             VARCHAR(16)  NOT NULL DEFAULT 'ok',
  agent_ts            TIMESTAMPTZ,
  server_ts           TIMESTAMPTZ  NOT NULL DEFAULT now(),
  PRIMARY KEY (node_id, device_index, time)
) PARTITION BY RANGE (time);

CREATE INDEX idx_gpu_metric_node_dev_time ON gpu_metric (node_id, device_index, time DESC);

COMMENT ON TABLE  gpu_metric                    IS 'GPU 卡级时序指标（按天分区，保留期可配）';
COMMENT ON COLUMN gpu_metric.time               IS '采样时间（服务端）';
COMMENT ON COLUMN gpu_metric.node_id            IS '节点标识';
COMMENT ON COLUMN gpu_metric.device_index       IS '节点内逻辑卡序号';
COMMENT ON COLUMN gpu_metric.gpu_uuid           IS 'GPU UUID（可空）';
COMMENT ON COLUMN gpu_metric.health             IS '健康：healthy/degraded/unreachable/unknown';
COMMENT ON COLUMN gpu_metric.quality            IS '数据质量：ok/suspect';
COMMENT ON COLUMN gpu_metric.server_ts          IS '入库时间（抗乱序）';

-- 兜底分区：应用分区维护缺失时的落点（查询不受影响）
CREATE TABLE gpu_metric_default PARTITION OF gpu_metric DEFAULT;

-- 初始分区：今天起 7 天
DO $$
DECLARE
  d date;
BEGIN
  FOR i IN 0..6 LOOP
    d := (CURRENT_DATE + i);
    EXECUTE format(
      'CREATE TABLE IF NOT EXISTS gpu_metric_%s PARTITION OF gpu_metric FOR VALUES FROM (%L) TO (%L)',
      to_char(d, 'YYYYMMDD'), d::timestamptz, (d + 1)::timestamptz);
  END LOOP;
END $$;
