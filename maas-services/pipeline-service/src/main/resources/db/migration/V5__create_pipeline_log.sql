-- =============================================================
-- V5__create_pipeline_log.sql
-- 用途：流水线热日志（30 天后归档到 maas-artifacts）
-- =============================================================

CREATE TABLE pipeline_run_log (
    id         BIGSERIAL PRIMARY KEY,
    tenant_id  BIGINT      NOT NULL,
    run_id     VARCHAR(64) NOT NULL,
    stage_key  VARCHAR(32),
    seq        BIGINT      NOT NULL,
    line       TEXT        NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT uk_pipeline_log_run_stage_seq UNIQUE (run_id, stage_key, seq)
);

COMMENT ON TABLE pipeline_run_log IS 'AI 训推流水线热日志';
COMMENT ON COLUMN pipeline_run_log.tenant_id IS '租户 ID';
COMMENT ON COLUMN pipeline_run_log.run_id IS '运行 ID';
COMMENT ON COLUMN pipeline_run_log.stage_key IS '阶段键，运行级日志可空';
COMMENT ON COLUMN pipeline_run_log.seq IS '阶段内递增序号';
COMMENT ON COLUMN pipeline_run_log.line IS '日志行';
COMMENT ON COLUMN pipeline_run_log.created_at IS '创建时间';

CREATE INDEX idx_pipeline_log_run_stage_seq
    ON pipeline_run_log (run_id, stage_key, seq);
