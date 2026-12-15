-- =============================================================
-- V7__create_pipeline_template.sql
-- 用途：流水线用户模板（私有/租户共享）
-- =============================================================

CREATE TABLE pipeline_template (
    id           BIGSERIAL PRIMARY KEY,
    tenant_id    BIGINT       NOT NULL,
    name         VARCHAR(128) NOT NULL,
    path_type    VARCHAR(32)  NOT NULL,
    template_key VARCHAR(64),
    config_json  JSONB,
    visibility   VARCHAR(16)  NOT NULL DEFAULT 'PRIVATE',
    created_by   BIGINT,
    created_at   TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at   TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT uk_pipeline_template_tenant_name UNIQUE (tenant_id, name)
);

COMMENT ON TABLE pipeline_template IS '流水线用户模板';
COMMENT ON COLUMN pipeline_template.tenant_id IS '租户 ID';
COMMENT ON COLUMN pipeline_template.name IS '模板名称';
COMMENT ON COLUMN pipeline_template.path_type IS '路径类型';
COMMENT ON COLUMN pipeline_template.template_key IS '训练/部署模板键';
COMMENT ON COLUMN pipeline_template.config_json IS '模板配置';
COMMENT ON COLUMN pipeline_template.visibility IS '可见性：PRIVATE/TENANT';
COMMENT ON COLUMN pipeline_template.created_by IS '创建人';
COMMENT ON COLUMN pipeline_template.created_at IS '创建时间';
COMMENT ON COLUMN pipeline_template.updated_at IS '更新时间';

CREATE INDEX idx_pipeline_template_tenant_visibility
    ON pipeline_template (tenant_id, visibility, updated_at DESC);
