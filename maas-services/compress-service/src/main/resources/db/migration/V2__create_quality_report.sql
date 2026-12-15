-- 质量报告快照：G0/金标/Judge/证据的只读聚合。
-- 源文件仍是事实源；本表只保存导入时的不可变快照与校验和。
CREATE TABLE quality_report (
  id              BIGINT PRIMARY KEY,
  tenant_id       BIGINT       NOT NULL,
  domain          VARCHAR(32)  NOT NULL DEFAULT 'compress',
  scope_type      VARCHAR(16)  NOT NULL,
  scope_id        BIGINT,
  report_type     VARCHAR(32)  NOT NULL,
  profile_ref     VARCHAR(32),
  status          VARCHAR(16),
  schema_version  VARCHAR(16)  NOT NULL,
  source_uri      TEXT,
  checksum        VARCHAR(128) NOT NULL,
  payload         JSONB        NOT NULL,
  imported_by     VARCHAR(128),
  imported_at     TIMESTAMPTZ  NOT NULL DEFAULT now()
);
CREATE INDEX idx_quality_report_lookup
  ON quality_report (tenant_id, domain, scope_type, scope_id, report_type, profile_ref, imported_at DESC);
CREATE INDEX idx_quality_report_checksum
  ON quality_report (tenant_id, domain, report_type, checksum);
COMMENT ON TABLE  quality_report IS '质量报告快照：压缩质量/G0 证据只读聚合';
COMMENT ON COLUMN quality_report.id IS '主键，雪花 ID';
COMMENT ON COLUMN quality_report.tenant_id IS '租户 ID';
COMMENT ON COLUMN quality_report.domain IS '领域：compress/training/serving';
COMMENT ON COLUMN quality_report.scope_type IS '范围：artifact/job/global';
COMMENT ON COLUMN quality_report.scope_id IS '范围 ID（global 为空）';
COMMENT ON COLUMN quality_report.report_type IS '报告类型：overview/golden/judge/gate';
COMMENT ON COLUMN quality_report.profile_ref IS '门禁 profile，如 D-029';
COMMENT ON COLUMN quality_report.status IS '报告结论状态';
COMMENT ON COLUMN quality_report.schema_version IS 'payload schema 版本';
COMMENT ON COLUMN quality_report.source_uri IS '源报告 URI';
COMMENT ON COLUMN quality_report.checksum IS 'payload SHA-256';
COMMENT ON COLUMN quality_report.payload IS '报告快照 JSONB';
COMMENT ON COLUMN quality_report.imported_by IS '导入人';
COMMENT ON COLUMN quality_report.imported_at IS '导入时间';
