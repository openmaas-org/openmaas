-- V4：数据集导入任务事件（ADR-0013 事件审计）
CREATE TABLE IF NOT EXISTS dataset_import_task_event (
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
CREATE INDEX IF NOT EXISTS idx_dataset_import_task_event_task ON dataset_import_task_event (task_id, id);
COMMENT ON TABLE dataset_import_task_event IS '数据集导入任务事件（幂等 eventId + 单调序）';
COMMENT ON COLUMN dataset_import_task_event.event IS '事件名（ADR-0013 规范）';
COMMENT ON COLUMN dataset_import_task_event.event_id IS '幂等键';
