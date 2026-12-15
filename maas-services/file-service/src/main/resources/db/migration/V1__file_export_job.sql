-- 大文件异步导出打包任务。
CREATE TABLE IF NOT EXISTS file_export_job (
  id BIGINT PRIMARY KEY,
  tenant_id BIGINT NOT NULL,
  user_id VARCHAR(64) NOT NULL,
  domain VARCHAR(32) NOT NULL,
  source_id BIGINT NOT NULL,
  status VARCHAR(16) NOT NULL,
  message TEXT,
  bucket VARCHAR(128),
  object_key VARCHAR(512),
  size_bytes BIGINT,
  file_count INT,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  started_at TIMESTAMPTZ,
  finished_at TIMESTAMPTZ,
  expires_at TIMESTAMPTZ
);
COMMENT ON TABLE file_export_job IS '大文件异步导出打包任务';
CREATE INDEX IF NOT EXISTS idx_file_export_user
  ON file_export_job (tenant_id, user_id, created_at DESC);
CREATE INDEX IF NOT EXISTS idx_file_export_expires
  ON file_export_job (expires_at);
