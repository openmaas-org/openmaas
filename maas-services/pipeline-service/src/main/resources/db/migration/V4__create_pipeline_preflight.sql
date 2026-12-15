-- =============================================================
-- V4__create_pipeline_preflight.sql
-- 用途：流水线预检快照
-- =============================================================

CREATE TABLE pipeline_run_preflight (
    id                  BIGSERIAL PRIMARY KEY,
    tenant_id           BIGINT      NOT NULL,
    run_id              VARCHAR(64) NOT NULL,
    status              VARCHAR(16) NOT NULL,
    policy_version      VARCHAR(32) NOT NULL,
    checks_json         JSONB       NOT NULL,
    confirmed_warnings  JSONB,
    checked_by          BIGINT,
    checked_at          TIMESTAMPTZ NOT NULL DEFAULT now(),
    created_at          TIMESTAMPTZ NOT NULL DEFAULT now()
);

COMMENT ON TABLE pipeline_run_preflight IS 'AI 训推流水线预检快照';
COMMENT ON COLUMN pipeline_run_preflight.tenant_id IS '租户 ID';
COMMENT ON COLUMN pipeline_run_preflight.run_id IS '运行 ID';
COMMENT ON COLUMN pipeline_run_preflight.status IS '预检状态：PASS/WARN/BLOCK';
COMMENT ON COLUMN pipeline_run_preflight.policy_version IS '预检规则版本';
COMMENT ON COLUMN pipeline_run_preflight.checks_json IS '完整检查项快照';
COMMENT ON COLUMN pipeline_run_preflight.confirmed_warnings IS '用户确认的警告';
COMMENT ON COLUMN pipeline_run_preflight.checked_by IS '执行预检的用户 ID';
COMMENT ON COLUMN pipeline_run_preflight.checked_at IS '预检时间';
COMMENT ON COLUMN pipeline_run_preflight.created_at IS '创建时间';

CREATE INDEX idx_pipeline_preflight_run_checked
    ON pipeline_run_preflight (run_id, checked_at DESC);
