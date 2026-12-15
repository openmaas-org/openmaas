-- GPU 预授权与 break-glass
ALTER TABLE gpu_lease ADD COLUMN IF NOT EXISTS break_glass BOOLEAN NOT NULL DEFAULT FALSE;
COMMENT ON COLUMN gpu_lease.break_glass IS '是否由 break-glass 静态预算准入';

CREATE TABLE gpu_reservation (
  id           BIGINT       PRIMARY KEY,
  tenant_id    BIGINT       NOT NULL DEFAULT 0,
  runtime_type VARCHAR(64)  NOT NULL,
  reserved_mb  BIGINT       NOT NULL,
  ttl_seconds  INT          NOT NULL DEFAULT 86400,
  enabled      BOOLEAN      NOT NULL DEFAULT TRUE,
  created_at   TIMESTAMPTZ  NOT NULL DEFAULT now(),
  updated_at   TIMESTAMPTZ  NOT NULL DEFAULT now()
);

COMMENT ON TABLE  gpu_reservation IS '关键 worker 静态预授权额度；匹配运行时获得预算上限和长 TTL';
COMMENT ON COLUMN gpu_reservation.runtime_type IS '运行时类型，如 imagegen-worker/translation-llm-worker';
COMMENT ON COLUMN gpu_reservation.reserved_mb IS '预授权预算（MiB）';
COMMENT ON COLUMN gpu_reservation.ttl_seconds IS '预授权租约 TTL（秒）';
CREATE UNIQUE INDEX uk_gpu_reservation_runtime ON gpu_reservation (tenant_id, runtime_type);

INSERT INTO gpu_reservation (id, tenant_id, runtime_type, reserved_mb, ttl_seconds, enabled)
VALUES
  (13001, 0, 'imagegen-worker', 45056, 86400, TRUE),
  (13002, 0, 'translation-llm-worker', 36864, 86400, TRUE)
ON CONFLICT (tenant_id, runtime_type) DO NOTHING;

CREATE TABLE gpu_break_glass (
  id          BIGINT       PRIMARY KEY,
  tenant_id   BIGINT       NOT NULL DEFAULT 0,
  actor       VARCHAR(64)  NOT NULL,
  reason      VARCHAR(256) NOT NULL,
  budget_mb   BIGINT       NOT NULL,
  expires_at  TIMESTAMPTZ  NOT NULL,
  revoked_at  TIMESTAMPTZ,
  created_at  TIMESTAMPTZ  NOT NULL DEFAULT now()
);

COMMENT ON TABLE  gpu_break_glass IS 'GPU break-glass 窗口；管理员限时启用静态预留预算';
COMMENT ON COLUMN gpu_break_glass.actor IS '开启/关闭操作者';
COMMENT ON COLUMN gpu_break_glass.reason IS '开启原因';
COMMENT ON COLUMN gpu_break_glass.budget_mb IS '窗口内允许使用的静态预算（MiB）';
COMMENT ON COLUMN gpu_break_glass.expires_at IS '窗口过期时间';
COMMENT ON COLUMN gpu_break_glass.revoked_at IS '提前关闭时间；非空表示已关闭';
CREATE INDEX idx_gpu_break_glass_active ON gpu_break_glass (tenant_id, expires_at DESC)
  WHERE revoked_at IS NULL;
