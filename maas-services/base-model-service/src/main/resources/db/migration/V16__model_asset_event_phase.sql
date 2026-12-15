-- =============================================================
-- V16__model_asset_event_phase.sql
-- 用途：扫描事件时间线补充「阶段」列，使连续 progress（running→running）可区分。
-- 说明：仅加可空列，向后兼容；事件表 model_asset_variant_event。
-- =============================================================
ALTER TABLE model_asset_variant_event ADD COLUMN IF NOT EXISTS phase VARCHAR(64);
COMMENT ON COLUMN model_asset_variant_event.phase IS '进度阶段（progress 事件：verifying/metadata_extracting/scanning/compliance_checking/completed）';
