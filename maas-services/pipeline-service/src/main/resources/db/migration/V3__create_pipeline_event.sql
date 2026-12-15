-- =============================================================
-- V3__create_pipeline_event.sql
-- 用途：流水线阶段事件
-- =============================================================

CREATE TABLE pipeline_stage_event (
    id           BIGSERIAL PRIMARY KEY,
    tenant_id    BIGINT       NOT NULL,
    run_id       VARCHAR(64)  NOT NULL,
    stage_key    VARCHAR(32),
    seq          BIGINT       NOT NULL,
    type         VARCHAR(64)  NOT NULL,
    payload_json JSONB,
    actor        VARCHAR(64),
    created_at   TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT uk_pipeline_event_run_seq UNIQUE (run_id, seq)
);

COMMENT ON TABLE pipeline_stage_event IS 'AI 训推流水线阶段事件';
COMMENT ON COLUMN pipeline_stage_event.tenant_id IS '租户 ID';
COMMENT ON COLUMN pipeline_stage_event.run_id IS '运行 ID';
COMMENT ON COLUMN pipeline_stage_event.stage_key IS '阶段键，运行级事件可空';
COMMENT ON COLUMN pipeline_stage_event.seq IS '运行内递增序号';
COMMENT ON COLUMN pipeline_stage_event.type IS '事件类型';
COMMENT ON COLUMN pipeline_stage_event.payload_json IS '事件负载';
COMMENT ON COLUMN pipeline_stage_event.actor IS '触发者';
COMMENT ON COLUMN pipeline_stage_event.created_at IS '创建时间';

CREATE INDEX idx_pipeline_event_run_seq
    ON pipeline_stage_event (run_id, seq);
