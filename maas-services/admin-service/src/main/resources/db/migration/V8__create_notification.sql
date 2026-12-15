-- 站内通知：平台统一承载，按租户/用户隔离。
CREATE TABLE IF NOT EXISTS notification (
  id BIGINT PRIMARY KEY,
  tenant_id BIGINT NOT NULL DEFAULT 0,
  user_id VARCHAR(64) NOT NULL,
  type VARCHAR(32) NOT NULL,
  title VARCHAR(200) NOT NULL,
  content TEXT,
  link VARCHAR(500),
  is_read BOOLEAN NOT NULL DEFAULT false,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  read_at TIMESTAMPTZ
);
COMMENT ON TABLE notification IS '站内通知';
CREATE INDEX IF NOT EXISTS idx_notification_user
  ON notification (tenant_id, user_id, is_read, created_at DESC);
