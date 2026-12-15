-- GPU 阈值告警：规则与事件
CREATE TABLE gpu_alert_rule (
  id               BIGINT PRIMARY KEY,
  tenant_id        BIGINT       NOT NULL DEFAULT 0,
  name             VARCHAR(128) NOT NULL,
  metric           VARCHAR(32)  NOT NULL,
  operator         VARCHAR(2)   NOT NULL,
  threshold        DOUBLE PRECISION NOT NULL,
  duration_seconds INT          NOT NULL DEFAULT 60,
  severity         VARCHAR(16)  NOT NULL DEFAULT 'warning',
  webhook          VARCHAR(512),
  enabled          SMALLINT     NOT NULL DEFAULT 1,
  created_at       TIMESTAMPTZ  NOT NULL DEFAULT now(),
  updated_at       TIMESTAMPTZ  NOT NULL DEFAULT now()
);
COMMENT ON TABLE gpu_alert_rule IS 'GPU 阈值告警规则';
COMMENT ON COLUMN gpu_alert_rule.metric IS '指标：util_percent/memory_utilization/temp_c/power_w/vram_used_bytes';
COMMENT ON COLUMN gpu_alert_rule.operator IS '比较：> >= < <=';
COMMENT ON COLUMN gpu_alert_rule.duration_seconds IS '持续满足时长（秒）';
COMMENT ON COLUMN gpu_alert_rule.severity IS '级别：info/warning/critical';
COMMENT ON COLUMN gpu_alert_rule.webhook IS '通知 Webhook（可空=仅落库）';

CREATE TABLE gpu_alert_event (
  id            BIGINT PRIMARY KEY,
  tenant_id     BIGINT      NOT NULL DEFAULT 0,
  rule_id       BIGINT      NOT NULL,
  node_id       VARCHAR(64),
  device_index  INT,
  metric        VARCHAR(32),
  value         DOUBLE PRECISION,
  severity      VARCHAR(16),
  status        VARCHAR(16) NOT NULL,
  message       TEXT,
  fired_at      TIMESTAMPTZ,
  resolved_at   TIMESTAMPTZ,
  created_at    TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX idx_gpu_alert_event_status ON gpu_alert_event (status, created_at DESC);
CREATE INDEX idx_gpu_alert_event_rule_dev ON gpu_alert_event (rule_id, node_id, device_index);
COMMENT ON TABLE gpu_alert_event IS 'GPU 告警事件（firing/resolved）';
