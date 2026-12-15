-- =============================================================
-- V14__quality_report_binding.sql
-- 用途：质量报告绑定平台数据资产，支持反查金标/校准版本
-- 说明：旧报告不回填，legacy_unlinked=true；新金标报告应带绑定
-- =============================================================

ALTER TABLE quality_report ADD COLUMN eval_set_id BIGINT;
ALTER TABLE quality_report ADD COLUMN dataset_checksum VARCHAR(128);
ALTER TABLE quality_report ADD COLUMN golden_release_version VARCHAR(64);
ALTER TABLE quality_report ADD COLUMN calibration_dataset_id BIGINT;
ALTER TABLE quality_report ADD COLUMN calibration_checksum VARCHAR(128);
ALTER TABLE quality_report ADD COLUMN legacy_unlinked BOOLEAN NOT NULL DEFAULT false;

COMMENT ON COLUMN quality_report.eval_set_id IS '逻辑引用 eval_set.id；金标报告绑定';
COMMENT ON COLUMN quality_report.dataset_checksum IS '金标数据集 checksum';
COMMENT ON COLUMN quality_report.golden_release_version IS '金标发布版本/冻结版本';
COMMENT ON COLUMN quality_report.calibration_dataset_id IS '逻辑引用 calibration dataset.id';
COMMENT ON COLUMN quality_report.calibration_checksum IS '校准数据集 checksum';
COMMENT ON COLUMN quality_report.legacy_unlinked IS '旧报告未绑定标记；true 表示仅历史保留';

UPDATE quality_report SET legacy_unlinked = true WHERE report_type = 'golden';

CREATE INDEX idx_quality_report_eval_set ON quality_report (tenant_id, eval_set_id) WHERE eval_set_id IS NOT NULL;
COMMENT ON INDEX idx_quality_report_eval_set IS '按金标集反查质量报告';
CREATE INDEX idx_quality_report_calibration ON quality_report (tenant_id, calibration_dataset_id) WHERE calibration_dataset_id IS NOT NULL;
COMMENT ON INDEX idx_quality_report_calibration IS '按校准集反查质量报告';
