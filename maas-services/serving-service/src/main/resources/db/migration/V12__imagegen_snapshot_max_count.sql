-- =============================================================
-- V12__imagegen_snapshot_max_count.sql
-- 用途：图像生成过程快照数量上限（默认 12，按任务可调）
-- =============================================================

ALTER TABLE imagegen_task
  ADD COLUMN snapshot_max_count INT NOT NULL DEFAULT 12;

COMMENT ON COLUMN imagegen_task.snapshot_max_count IS '任务过程快照数量上限 1-30；超限时均匀降采样并保留末尾';
