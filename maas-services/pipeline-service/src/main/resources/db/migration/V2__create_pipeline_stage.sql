-- =============================================================
-- V2__create_pipeline_stage.sql
-- 用途：流水线阶段
-- =============================================================

CREATE TABLE pipeline_stage (
    id            BIGSERIAL PRIMARY KEY,
    tenant_id     BIGINT       NOT NULL,
    run_id        VARCHAR(64)  NOT NULL,
    stage_key     VARCHAR(32)  NOT NULL,
    stage_order   INT          NOT NULL,
    status        VARCHAR(32)  NOT NULL,
    reused        BOOLEAN      NOT NULL DEFAULT false,
    source_type   VARCHAR(32),
    source_id     BIGINT,
    attempt       INT          NOT NULL DEFAULT 0,
    config_json   JSONB,
    metrics_json  JSONB,
    started_at    TIMESTAMPTZ,
    finished_at   TIMESTAMPTZ,
    error_code    VARCHAR(64),
    error_message TEXT,
    created_at    TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at    TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT uk_pipeline_stage_run_key UNIQUE (run_id, stage_key)
);

COMMENT ON TABLE pipeline_stage IS 'AI 训推流水线阶段';
COMMENT ON COLUMN pipeline_stage.tenant_id IS '租户 ID';
COMMENT ON COLUMN pipeline_stage.run_id IS '运行 ID';
COMMENT ON COLUMN pipeline_stage.stage_key IS '阶段键：BASE_MODEL/DATASET/TRAINING/ARTIFACT/INFERENCE';
COMMENT ON COLUMN pipeline_stage.stage_order IS '阶段顺序';
COMMENT ON COLUMN pipeline_stage.status IS '阶段状态';
COMMENT ON COLUMN pipeline_stage.reused IS '是否复用已有资源';
COMMENT ON COLUMN pipeline_stage.source_type IS '产物类型';
COMMENT ON COLUMN pipeline_stage.source_id IS '产物 ID';
COMMENT ON COLUMN pipeline_stage.attempt IS '阶段执行次数';
COMMENT ON COLUMN pipeline_stage.config_json IS '阶段配置快照';
COMMENT ON COLUMN pipeline_stage.metrics_json IS '阶段指标';
COMMENT ON COLUMN pipeline_stage.started_at IS '开始时间';
COMMENT ON COLUMN pipeline_stage.finished_at IS '结束时间';
COMMENT ON COLUMN pipeline_stage.error_code IS '错误码';
COMMENT ON COLUMN pipeline_stage.error_message IS '错误信息';
COMMENT ON COLUMN pipeline_stage.created_at IS '创建时间';
COMMENT ON COLUMN pipeline_stage.updated_at IS '更新时间';

CREATE INDEX idx_pipeline_stage_run_order
    ON pipeline_stage (run_id, stage_order);
