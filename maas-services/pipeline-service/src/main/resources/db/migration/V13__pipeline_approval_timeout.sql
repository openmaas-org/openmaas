-- =============================================================
-- V13__pipeline_approval_timeout.sql
-- 用途：审批超时提醒去重
-- =============================================================

ALTER TABLE pipeline_run ADD COLUMN approval_timeout_notified BOOLEAN NOT NULL DEFAULT false;
COMMENT ON COLUMN pipeline_run.approval_timeout_notified IS '审批超时提醒是否已发送';
