-- =============================================================
-- V5__dataset_import_task_retry.sql
-- 用途：数据集导入任务增加自动重试计数（失败无限/有限重试）
-- =============================================================

ALTER TABLE dataset_import_task ADD COLUMN retry_count INT NOT NULL DEFAULT 0;
COMMENT ON COLUMN dataset_import_task.retry_count IS '自动重试次数（0 起）';

CREATE INDEX idx_dataset_import_failed ON dataset_import_task (tenant_id, finished_at)
  WHERE deleted = 0 AND status = 'failed';
COMMENT ON INDEX idx_dataset_import_failed IS '按失败时间扫描自动重试';
