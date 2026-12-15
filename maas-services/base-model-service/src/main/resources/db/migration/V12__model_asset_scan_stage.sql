-- =============================================================
-- V12__model_asset_scan_stage.sql
-- 用途：基模收尾扫描「每阶段耗时」（按 task+variant+phase）
-- =============================================================
CREATE TABLE IF NOT EXISTS model_asset_scan_stage (
  id          BIGINT PRIMARY KEY,
  tenant_id   BIGINT       NOT NULL,
  task_id     BIGINT       NOT NULL,
  variant     VARCHAR(128),
  phase       VARCHAR(32)  NOT NULL,
  started_at  TIMESTAMPTZ,
  finished_at TIMESTAMPTZ,
  duration_ms INT,
  detail      TEXT
);
COMMENT ON TABLE model_asset_scan_stage IS '基模收尾扫描阶段耗时（verifying/scanning/metadata_extracting/compliance_checking）';
COMMENT ON COLUMN model_asset_scan_stage.phase IS '阶段：verifying/scanning/metadata_extracting/compliance_checking';
COMMENT ON COLUMN model_asset_scan_stage.duration_ms IS '阶段耗时（毫秒）';

CREATE UNIQUE INDEX IF NOT EXISTS uq_model_asset_stage
  ON model_asset_scan_stage (task_id, variant, phase);
