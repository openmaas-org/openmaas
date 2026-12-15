-- =============================================================
-- V12__cleanup_pending_unique.sql
-- 用途：同一失败 run 只允许一个 pending 清理请求。
-- =============================================================

CREATE UNIQUE INDEX IF NOT EXISTS uq_compression_cleanup_pending
  ON compression_cleanup_job (tenant_id, job_id)
  WHERE status = 'pending';
COMMENT ON INDEX uq_compression_cleanup_pending IS '同一任务仅一个待清理请求';
