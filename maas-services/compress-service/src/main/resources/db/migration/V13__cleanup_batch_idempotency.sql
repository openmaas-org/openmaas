-- =============================================================
-- V13__cleanup_batch_idempotency.sql
-- 用途：批量清理提交幂等。
-- =============================================================

CREATE TABLE IF NOT EXISTS compression_cleanup_idempotency (
  id            BIGINT PRIMARY KEY,
  tenant_id     BIGINT       NOT NULL,
  user_id       VARCHAR(128) NOT NULL,
  idem_key      VARCHAR(128) NOT NULL,
  request_hash  VARCHAR(64)  NOT NULL,
  result_json   TEXT,
  created_at    TIMESTAMPTZ  NOT NULL DEFAULT now(),
  expires_at    TIMESTAMPTZ  NOT NULL
);

CREATE UNIQUE INDEX IF NOT EXISTS uq_cleanup_idem
  ON compression_cleanup_idempotency (tenant_id, user_id, idem_key);
CREATE INDEX IF NOT EXISTS idx_cleanup_idem_expire
  ON compression_cleanup_idempotency (expires_at);
COMMENT ON TABLE compression_cleanup_idempotency IS '批量清理提交幂等记录（24h）';
