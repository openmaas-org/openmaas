-- =============================================================
-- V11__compression_cleanup.sql
-- 用途：压缩失败 run 前缀清理请求（7 天缓冲）。
-- =============================================================

CREATE TABLE compression_cleanup_job (
  id              BIGINT PRIMARY KEY,
  tenant_id       BIGINT       NOT NULL,
  job_id          BIGINT       NOT NULL,
  prefix          VARCHAR(512) NOT NULL,
  status          VARCHAR(16)  NOT NULL DEFAULT 'pending',
  reason          TEXT,
  requested_by    VARCHAR(128),
  requested_at    TIMESTAMPTZ  NOT NULL DEFAULT now(),
  purge_after     TIMESTAMPTZ  NOT NULL,
  purged_at       TIMESTAMPTZ,
  bytes           BIGINT       NOT NULL DEFAULT 0,
  object_count    INT          NOT NULL DEFAULT 0,
  error_message   TEXT
);

COMMENT ON TABLE  compression_cleanup_job IS '失败/取消 run 前缀清理请求；pending 保留 7 天后删除对象';
COMMENT ON COLUMN compression_cleanup_job.status IS 'pending/cancelled/purged/blocked';
COMMENT ON COLUMN compression_cleanup_job.prefix IS 'MinIO 对象前缀（不含 bucket）';

CREATE INDEX idx_compression_cleanup_due
  ON compression_cleanup_job (status, purge_after);
