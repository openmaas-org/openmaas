-- =============================================================
-- V9__pipeline_run_approval.sql
-- 用途：流水线运行审批
-- =============================================================

ALTER TABLE pipeline_run ADD COLUMN approval_status VARCHAR(16) NOT NULL DEFAULT 'NOT_REQUIRED';
ALTER TABLE pipeline_run ADD COLUMN approval_note VARCHAR(512);
ALTER TABLE pipeline_run ADD COLUMN approved_by BIGINT;
ALTER TABLE pipeline_run ADD COLUMN approved_at TIMESTAMPTZ;

COMMENT ON COLUMN pipeline_run.approval_status IS '审批状态：NOT_REQUIRED/PENDING/APPROVED/REJECTED';
COMMENT ON COLUMN pipeline_run.approval_note IS '审批备注';
COMMENT ON COLUMN pipeline_run.approved_by IS '审批人';
COMMENT ON COLUMN pipeline_run.approved_at IS '审批时间';
