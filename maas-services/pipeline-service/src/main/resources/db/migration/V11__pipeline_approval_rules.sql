-- =============================================================
-- V11__pipeline_approval_rules.sql
-- 用途：自动审批规则、多人审批与审批人数
-- =============================================================

ALTER TABLE pipeline_run ADD COLUMN approval_required INT NOT NULL DEFAULT 0;
ALTER TABLE pipeline_run ADD COLUMN approval_approved INT NOT NULL DEFAULT 0;
COMMENT ON COLUMN pipeline_run.approval_required IS '需要审批人数';
COMMENT ON COLUMN pipeline_run.approval_approved IS '已通过人数';

CREATE TABLE pipeline_approval_rule (
    id                   BIGSERIAL PRIMARY KEY,
    tenant_id            BIGINT       NOT NULL,
    name                 VARCHAR(128) NOT NULL,
    path_type            VARCHAR(32),
    min_estimated_cny    NUMERIC(14,2) NOT NULL DEFAULT 0,
    required_approvals   INT          NOT NULL DEFAULT 1,
    priority             INT          NOT NULL DEFAULT 0,
    enabled              BOOLEAN      NOT NULL DEFAULT true,
    created_at           TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at           TIMESTAMPTZ  NOT NULL DEFAULT now()
);
COMMENT ON TABLE pipeline_approval_rule IS '流水线自动审批规则';
COMMENT ON COLUMN pipeline_approval_rule.path_type IS '路径类型；空=所有路径';
COMMENT ON COLUMN pipeline_approval_rule.min_estimated_cny IS '最低预估成本；0=不限制';
COMMENT ON COLUMN pipeline_approval_rule.required_approvals IS '需要审批人数';

CREATE TABLE pipeline_run_approval (
    id          BIGSERIAL PRIMARY KEY,
    tenant_id   BIGINT      NOT NULL,
    run_id      VARCHAR(64) NOT NULL,
    approver_id BIGINT,
    decision    VARCHAR(16) NOT NULL,
    note        VARCHAR(512),
    created_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT uk_pipeline_run_approver UNIQUE (run_id, approver_id)
);
COMMENT ON TABLE pipeline_run_approval IS '流水线运行审批记录';
COMMENT ON COLUMN pipeline_run_approval.decision IS 'APPROVED/REJECTED';
