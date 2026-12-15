-- =============================================================
-- V7__model_pull_task_lifecycle.sql
-- 用途：拉取任务对齐 ADR-0013：重试计数 + 事件审计表
-- =============================================================

ALTER TABLE model_pull_task ADD COLUMN IF NOT EXISTS retry_count INT NOT NULL DEFAULT 0;
COMMENT ON COLUMN model_pull_task.retry_count IS '自动重试次数（0 起）';

CREATE TABLE IF NOT EXISTS model_pull_task_event (
  id           BIGINT PRIMARY KEY,
  tenant_id    BIGINT      NOT NULL,
  task_id      BIGINT      NOT NULL,
  event        VARCHAR(64) NOT NULL,
  from_wire    VARCHAR(32),
  to_wire      VARCHAR(32),
  operator     VARCHAR(64),
  detail       TEXT,
  event_id     VARCHAR(64),
  created_at   TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX IF NOT EXISTS idx_model_pull_task_event_task ON model_pull_task_event (task_id, id);
COMMENT ON TABLE  model_pull_task_event IS '拉取任务事件（ADR-0013 事件审计）';
COMMENT ON COLUMN model_pull_task_event.event IS '事件名';
COMMENT ON COLUMN model_pull_task_event.event_id IS '幂等键';

CREATE INDEX IF NOT EXISTS idx_model_pull_failed ON model_pull_task (tenant_id, finished_at)
  WHERE deleted = 0 AND status = 'failed';
COMMENT ON INDEX idx_model_pull_failed IS '按失败时间扫描自动重试';
