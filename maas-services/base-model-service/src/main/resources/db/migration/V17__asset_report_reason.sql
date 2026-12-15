-- =============================================================
-- V17__asset_report_reason.sql
-- 用途：(1) 扫描任务记录每次扫描的聚合报告 URI（版本化留痕）；
--       (2) 变体记录非 ready 的具体原因（primaryReason），供 ack/reject 决策。
-- =============================================================
ALTER TABLE model_asset_scan_task ADD COLUMN IF NOT EXISTS report_uri VARCHAR(512);
COMMENT ON COLUMN model_asset_scan_task.report_uri IS '本次扫描聚合报告 URI（版本化 _scan_reports/<taskId>/，过程痕迹）';

ALTER TABLE model_asset_variant ADD COLUMN IF NOT EXISTS reason_json TEXT;
COMMENT ON COLUMN model_asset_variant.reason_json IS '非 ready 变体的主原因 JSON（code/severity/message/source），供前端展示与决策';
