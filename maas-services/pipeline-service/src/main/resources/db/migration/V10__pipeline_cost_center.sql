-- =============================================================
-- V10__pipeline_cost_center.sql
-- 用途：部门/项目成本中心树与预算
-- =============================================================

CREATE TABLE pipeline_cost_center (
    id         BIGSERIAL PRIMARY KEY,
    tenant_id  BIGINT       NOT NULL,
    parent_id  BIGINT,
    type       VARCHAR(16)  NOT NULL,
    code       VARCHAR(64)  NOT NULL,
    name       VARCHAR(128) NOT NULL,
    status     VARCHAR(16)  NOT NULL DEFAULT 'ACTIVE',
    created_at TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT uk_pipeline_cost_center_code UNIQUE (tenant_id, code)
);
COMMENT ON TABLE pipeline_cost_center IS '流水线成本中心（部门/项目）';
COMMENT ON COLUMN pipeline_cost_center.id IS '主键';
COMMENT ON COLUMN pipeline_cost_center.tenant_id IS '租户 ID';
COMMENT ON COLUMN pipeline_cost_center.parent_id IS '父成本中心';
COMMENT ON COLUMN pipeline_cost_center.type IS '类型：DEPARTMENT/PROJECT';
COMMENT ON COLUMN pipeline_cost_center.code IS '编码';
COMMENT ON COLUMN pipeline_cost_center.name IS '名称';
COMMENT ON COLUMN pipeline_cost_center.status IS '状态';
COMMENT ON COLUMN pipeline_cost_center.created_at IS '创建时间';
COMMENT ON COLUMN pipeline_cost_center.updated_at IS '更新时间';

CREATE TABLE pipeline_budget (
    id             BIGSERIAL PRIMARY KEY,
    tenant_id      BIGINT       NOT NULL,
    cost_center_id BIGINT,
    period_month   VARCHAR(7)   NOT NULL,
    amount_cny     NUMERIC(14,2) NOT NULL DEFAULT 0,
    created_at     TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at     TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT uk_pipeline_budget_scope UNIQUE (tenant_id, cost_center_id, period_month)
);
COMMENT ON TABLE pipeline_budget IS '流水线成本预算';
COMMENT ON COLUMN pipeline_budget.tenant_id IS '租户 ID';
COMMENT ON COLUMN pipeline_budget.cost_center_id IS '成本中心；空=租户级预算';
COMMENT ON COLUMN pipeline_budget.period_month IS '预算月份 yyyy-MM';
COMMENT ON COLUMN pipeline_budget.amount_cny IS '预算金额';
COMMENT ON COLUMN pipeline_budget.created_at IS '创建时间';
COMMENT ON COLUMN pipeline_budget.updated_at IS '更新时间';
