-- =============================================================
-- V14__model_asset_scan_errors.sql
-- 用途：收尾扫描错误可读性——变体校验明细/结构化错误 + 任务结果汇总
-- =============================================================

-- 变体：完整校验项（含 severity/reasonCode）与结构化错误
ALTER TABLE model_asset_variant ADD COLUMN IF NOT EXISTS checks_json TEXT;
ALTER TABLE model_asset_variant ADD COLUMN IF NOT EXISTS error_json TEXT;
COMMENT ON COLUMN model_asset_variant.checks_json IS '完整性校验项 JSON 数组（kind/ok/tool/toolVersion/detail/severity/reasonCode）';
COMMENT ON COLUMN model_asset_variant.error_json IS '变体结构化错误 JSON（code/message/detail/tool/toolVersion/count）';

-- 任务：聚合结果汇总（各状态计数）
ALTER TABLE model_asset_scan_task ADD COLUMN IF NOT EXISTS summary_json TEXT;
COMMENT ON COLUMN model_asset_scan_task.summary_json IS '扫描结果汇总 JSON（total/ready/warn/failed/quarantined/blocked）';
