-- =============================================================
-- V9__cleanup_pending_unique.sql
-- 用途：同一制品只允许一个 pending 清理请求。
-- =============================================================

CREATE UNIQUE INDEX IF NOT EXISTS uq_artifact_cleanup_pending
  ON artifact_cleanup_job (tenant_id, artifact_id)
  WHERE status = 'pending';
COMMENT ON INDEX uq_artifact_cleanup_pending IS '同一制品仅一个待清理请求';
