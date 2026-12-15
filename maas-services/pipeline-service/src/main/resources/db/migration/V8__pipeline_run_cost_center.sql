-- =============================================================
-- V8__pipeline_run_cost_center.sql
-- 用途：流水线运行成本归属（部门/项目）
-- =============================================================

ALTER TABLE pipeline_run ADD COLUMN department_id VARCHAR(64);
ALTER TABLE pipeline_run ADD COLUMN project_id VARCHAR(64);

COMMENT ON COLUMN pipeline_run.department_id IS '成本归属部门';
COMMENT ON COLUMN pipeline_run.project_id IS '成本归属项目';

CREATE INDEX idx_pipeline_run_cost_center
    ON pipeline_run (tenant_id, department_id, project_id, created_at DESC);
