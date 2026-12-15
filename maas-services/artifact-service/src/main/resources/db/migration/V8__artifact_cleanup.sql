-- =============================================================
-- V8__artifact_cleanup.sql
-- 用途：制品清理请求、7 天缓冲与物理删除。
-- =============================================================

ALTER TABLE model_artifact ADD COLUMN IF NOT EXISTS deleted_at TIMESTAMPTZ;
ALTER TABLE model_artifact ADD COLUMN IF NOT EXISTS delete_reason TEXT;
ALTER TABLE model_artifact ADD COLUMN IF NOT EXISTS cleanup_job_id BIGINT;
ALTER TABLE model_artifact ADD COLUMN IF NOT EXISTS previous_status VARCHAR(16);

COMMENT ON COLUMN model_artifact.deleted_at IS '软删除时间';
COMMENT ON COLUMN model_artifact.delete_reason IS '清理原因';
COMMENT ON COLUMN model_artifact.cleanup_job_id IS '清理任务 ID';
COMMENT ON COLUMN model_artifact.previous_status IS '清理前状态，用于取消恢复';

CREATE TABLE artifact_cleanup_job (
  id              BIGINT PRIMARY KEY,
  tenant_id       BIGINT       NOT NULL,
  artifact_id     BIGINT       NOT NULL,
  status          VARCHAR(16)  NOT NULL DEFAULT 'pending',
  reason          TEXT,
  requested_by    VARCHAR(128),
  requested_at    TIMESTAMPTZ  NOT NULL DEFAULT now(),
  purge_after     TIMESTAMPTZ  NOT NULL,
  purged_at       TIMESTAMPTZ,
  size_bytes      BIGINT,
  error_message   TEXT
);

COMMENT ON TABLE  artifact_cleanup_job IS '制品清理请求；pending 保留 7 天后物理删除';
COMMENT ON COLUMN artifact_cleanup_job.status IS 'pending/cancelled/purged/blocked';
COMMENT ON COLUMN artifact_cleanup_job.purge_after IS '允许物理删除的时间';
COMMENT ON COLUMN artifact_cleanup_job.size_bytes IS '制品体积快照';

CREATE INDEX idx_artifact_cleanup_due
  ON artifact_cleanup_job (status, purge_after);
COMMENT ON INDEX idx_artifact_cleanup_due IS '扫描到期清理任务';
