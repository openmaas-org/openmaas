-- AI-MaaS - AI Model as a Service Platform
-- Copyright (c) 2026 清如许 <solomonxu@163.com>
-- SPDX-License-Identifier: Apache-2.0
--
-- V2：计量与告警：usage_daily（按天指标/成本）、alert_event（配额告警）

CREATE TABLE usage_daily (
  id          BIGINT        PRIMARY KEY,
  tenant_id   BIGINT        NOT NULL DEFAULT 0,
  usage_date  DATE          NOT NULL,
  metric      VARCHAR(32)   NOT NULL,
  quantity    NUMERIC(20,4) NOT NULL DEFAULT 0,
  cost_cents  NUMERIC(20,4) NOT NULL DEFAULT 0,
  created_at  TIMESTAMPTZ   NOT NULL DEFAULT now(),
  updated_at  TIMESTAMPTZ   NOT NULL DEFAULT now()
);
COMMENT ON TABLE  usage_daily            IS '租户每日用量与成本';
COMMENT ON COLUMN usage_daily.id         IS '主键，雪花 ID';
COMMENT ON COLUMN usage_daily.tenant_id  IS '租户 ID';
COMMENT ON COLUMN usage_daily.usage_date IS '统计日期';
COMMENT ON COLUMN usage_daily.metric     IS '指标：assistant.calls/assistant.tokens/training.seconds/gpu.seconds';
COMMENT ON COLUMN usage_daily.quantity   IS '用量（次/Token/秒）';
COMMENT ON COLUMN usage_daily.cost_cents IS '成本（分）';
COMMENT ON COLUMN usage_daily.created_at IS '创建时间';
COMMENT ON COLUMN usage_daily.updated_at IS '更新时间';
CREATE UNIQUE INDEX uk_usage_daily ON usage_daily (tenant_id, usage_date, metric);
COMMENT ON INDEX uk_usage_daily IS '同租户同日同指标唯一';
CREATE INDEX idx_usage_daily_period ON usage_daily (tenant_id, usage_date);
COMMENT ON INDEX idx_usage_daily_period IS '按租户按日期聚合';

CREATE TABLE alert_event (
  id           BIGINT        PRIMARY KEY,
  tenant_id    BIGINT        NOT NULL DEFAULT 0,
  period       VARCHAR(7)    NOT NULL,
  type         VARCHAR(32)   NOT NULL,
  threshold    NUMERIC(10,2) NOT NULL,
  actual       NUMERIC(20,4) NOT NULL,
  message      VARCHAR(512),
  acknowledged BOOLEAN       NOT NULL DEFAULT false,
  created_at   TIMESTAMPTZ   NOT NULL DEFAULT now()
);
COMMENT ON TABLE  alert_event              IS '配额阈值告警';
COMMENT ON COLUMN alert_event.id           IS '主键，雪花 ID';
COMMENT ON COLUMN alert_event.tenant_id    IS '租户 ID';
COMMENT ON COLUMN alert_event.period       IS '账期（yyyy-MM）';
COMMENT ON COLUMN alert_event.type         IS '指标类型：cost/tokens/gpu_hours';
COMMENT ON COLUMN alert_event.threshold    IS '触发阈值（百分比 80/100）';
COMMENT ON COLUMN alert_event.actual       IS '触发时实际占比（%）';
COMMENT ON COLUMN alert_event.message      IS '告警信息';
COMMENT ON COLUMN alert_event.acknowledged IS '是否已确认';
COMMENT ON COLUMN alert_event.created_at   IS '创建时间';
CREATE UNIQUE INDEX uk_alert_event ON alert_event (tenant_id, period, type, threshold);
COMMENT ON INDEX uk_alert_event IS '同租户同账期同类型同阈值唯一（去重）';
