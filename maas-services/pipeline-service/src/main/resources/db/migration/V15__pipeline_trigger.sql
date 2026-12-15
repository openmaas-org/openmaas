-- =============================================================
-- V15__pipeline_trigger.sql
-- 用途：Cron / Webhook 触发流水线运行
-- =============================================================

CREATE TABLE pipeline_trigger (
    id              BIGSERIAL PRIMARY KEY,
    tenant_id       BIGINT       NOT NULL,
    name            VARCHAR(128) NOT NULL,
    trigger_type    VARCHAR(16)  NOT NULL,
    cron_expr       VARCHAR(128),
    webhook_token   VARCHAR(64)  NOT NULL,
    config_json     JSONB        NOT NULL,
    enabled         BOOLEAN      NOT NULL DEFAULT true,
    next_run_at     TIMESTAMPTZ,
    last_run_at     TIMESTAMPTZ,
    created_by      BIGINT,
    created_at      TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at      TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT uk_pipeline_trigger_token UNIQUE (webhook_token)
);
COMMENT ON TABLE pipeline_trigger IS '流水线触发器';
COMMENT ON COLUMN pipeline_trigger.trigger_type IS '触发器类型：CRON/WEBHOOK';
COMMENT ON COLUMN pipeline_trigger.cron_expr IS 'Cron 表达式（CRON）';
COMMENT ON COLUMN pipeline_trigger.webhook_token IS 'Webhook 调用令牌';
COMMENT ON COLUMN pipeline_trigger.config_json IS '创建运行请求 JSON';
COMMENT ON COLUMN pipeline_trigger.next_run_at IS '下一次触发时间';
COMMENT ON COLUMN pipeline_trigger.last_run_at IS '最近触发时间';

CREATE INDEX idx_pipeline_trigger_tenant ON pipeline_trigger (tenant_id, created_at DESC);
CREATE INDEX idx_pipeline_trigger_due ON pipeline_trigger (enabled, next_run_at);
