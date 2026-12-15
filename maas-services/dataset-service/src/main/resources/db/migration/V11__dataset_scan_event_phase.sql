-- =============================================================
-- V11__dataset_scan_event_phase.sql
-- 用途：数据集扫描事件时间线补充「阶段」列，使连续 progress（running→running）可区分。
-- 说明：仅加可空列，向后兼容；事件表 dataset_scan_event。
-- =============================================================
ALTER TABLE dataset_scan_event ADD COLUMN IF NOT EXISTS phase VARCHAR(64);
COMMENT ON COLUMN dataset_scan_event.phase IS '进度阶段（progress 事件：verifying/compliance_checking/completed 等）';
