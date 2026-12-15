-- =============================================================
-- V21__pipeline_run_archive.sql
-- 用途：AI 流水线运行记录归档（Redis 7 天之外的持久化副本）
-- =============================================================

CREATE TABLE IF NOT EXISTS pipeline_run_archive (
    id           BIGSERIAL PRIMARY KEY,
    tenant_id    BIGINT       NOT NULL,
    run_id       VARCHAR(128) NOT NULL,
    status       VARCHAR(32),
    payload_json JSONB        NOT NULL,
    created_at   TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at   TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT uk_pipeline_run_archive UNIQUE (tenant_id, run_id)
);

COMMENT ON TABLE pipeline_run_archive IS 'AI 流水线运行记录归档';
COMMENT ON COLUMN pipeline_run_archive.tenant_id IS '租户 ID';
COMMENT ON COLUMN pipeline_run_archive.run_id IS 'Runner 运行 ID';
COMMENT ON COLUMN pipeline_run_archive.status IS '运行状态快照';
COMMENT ON COLUMN pipeline_run_archive.payload_json IS '运行记录完整 JSON（阶段/日志/指标）';
COMMENT ON COLUMN pipeline_run_archive.created_at IS '创建时间';
COMMENT ON COLUMN pipeline_run_archive.updated_at IS '更新时间';

CREATE INDEX IF NOT EXISTS idx_pipeline_run_archive_tenant_updated
    ON pipeline_run_archive (tenant_id, updated_at DESC);
