-- =============================================================
-- V11__artifact_legal_hold.sql
-- 用途：制品 legal hold 与保留期。
-- =============================================================

ALTER TABLE model_artifact ADD COLUMN IF NOT EXISTS legal_hold BOOLEAN NOT NULL DEFAULT false;
ALTER TABLE model_artifact ADD COLUMN IF NOT EXISTS legal_hold_reason TEXT;
ALTER TABLE model_artifact ADD COLUMN IF NOT EXISTS retention_until TIMESTAMPTZ;

COMMENT ON COLUMN model_artifact.legal_hold IS '是否处于 legal hold；为 true 时禁止清理';
COMMENT ON COLUMN model_artifact.legal_hold_reason IS 'legal hold 原因';
COMMENT ON COLUMN model_artifact.retention_until IS '保留到该时间；未到期禁止清理';
