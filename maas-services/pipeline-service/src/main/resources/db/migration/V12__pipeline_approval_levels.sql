-- =============================================================
-- V12__pipeline_approval_levels.sql
-- 用途：串行多级审批与角色
-- =============================================================

ALTER TABLE pipeline_approval_rule ADD COLUMN levels_json TEXT;
ALTER TABLE pipeline_run ADD COLUMN approval_level INT NOT NULL DEFAULT 0;
ALTER TABLE pipeline_run ADD COLUMN approval_total_levels INT NOT NULL DEFAULT 0;
ALTER TABLE pipeline_run ADD COLUMN approval_levels_json TEXT;
ALTER TABLE pipeline_run_approval ADD COLUMN level_order INT NOT NULL DEFAULT 1;
ALTER TABLE pipeline_run_approval DROP CONSTRAINT IF EXISTS uk_pipeline_run_approver;
ALTER TABLE pipeline_run_approval ADD CONSTRAINT uk_pipeline_run_approver_level UNIQUE (run_id, approver_id, level_order);

COMMENT ON COLUMN pipeline_approval_rule.levels_json IS '串行审批层级 JSON: [{"role":"TENANT_ADMIN","count":1}]';
COMMENT ON COLUMN pipeline_run.approval_level IS '当前审批层级（1-based）';
COMMENT ON COLUMN pipeline_run.approval_total_levels IS '审批总层级';
COMMENT ON COLUMN pipeline_run.approval_levels_json IS '运行时审批层级快照';
COMMENT ON COLUMN pipeline_run_approval.level_order IS '审批层级';
