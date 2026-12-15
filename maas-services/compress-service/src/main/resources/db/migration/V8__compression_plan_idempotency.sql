-- 方案创建幂等：同一租户/用户/Idempotency-Key 在 TTL 内只创建一次。
CREATE TABLE IF NOT EXISTS compression_plan_idempotency (
  id BIGINT PRIMARY KEY,
  tenant_id BIGINT NOT NULL,
  user_id VARCHAR(64) NOT NULL,
  idem_key VARCHAR(128) NOT NULL,
  request_hash VARCHAR(64) NOT NULL,
  plan_id BIGINT NOT NULL,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  expires_at TIMESTAMPTZ NOT NULL
);
COMMENT ON TABLE compression_plan_idempotency IS '方案创建幂等记录';
CREATE UNIQUE INDEX IF NOT EXISTS uq_plan_idem
  ON compression_plan_idempotency (tenant_id, user_id, idem_key);
CREATE INDEX IF NOT EXISTS idx_plan_idem_expires
  ON compression_plan_idempotency (expires_at);
