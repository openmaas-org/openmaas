-- =============================================================
-- V18__training_checkpoint.sql
-- 用途：训练检查点元数据（DB 优先查询；旧产物可扫描回填）
-- 约束：job_id 逻辑引用 training_job.id（不建物理 FK）；唯一 (job_id, step)
-- =============================================================
CREATE TABLE IF NOT EXISTS checkpoint (
  id            BIGINT PRIMARY KEY,
  tenant_id     BIGINT       NOT NULL,
  job_id        BIGINT       NOT NULL,
  step          INT          NOT NULL,
  epoch         DOUBLE PRECISION,
  uri           VARCHAR(512) NOT NULL,
  size_bytes    BIGINT       NOT NULL DEFAULT 0,
  file_count    INT          NOT NULL DEFAULT 0,
  checksum      VARCHAR(64),
  device        VARCHAR(32),
  manifest_json TEXT,
  source        VARCHAR(16)  NOT NULL DEFAULT 'runtime',
  stale         BOOLEAN      NOT NULL DEFAULT FALSE,
  created_at    TIMESTAMPTZ  NOT NULL DEFAULT now(),
  updated_at    TIMESTAMPTZ  NOT NULL DEFAULT now()
);

COMMENT ON TABLE  checkpoint IS '训练检查点元数据（运行时上报/产物扫描回填）';
COMMENT ON COLUMN checkpoint.id            IS '主键，雪花 ID';
COMMENT ON COLUMN checkpoint.tenant_id     IS '租户 ID';
COMMENT ON COLUMN checkpoint.job_id        IS '逻辑引用 training_job.id';
COMMENT ON COLUMN checkpoint.step          IS '训练步数';
COMMENT ON COLUMN checkpoint.epoch         IS 'epoch（可空）';
COMMENT ON COLUMN checkpoint.uri           IS '检查点对象前缀 s3://...';
COMMENT ON COLUMN checkpoint.size_bytes    IS '体积（字节）';
COMMENT ON COLUMN checkpoint.file_count    IS '文件数';
COMMENT ON COLUMN checkpoint.checksum      IS '完整性校验和 sha256';
COMMENT ON COLUMN checkpoint.device        IS '保存时设备（cpu/cuda:0 等）';
COMMENT ON COLUMN checkpoint.manifest_json IS '检查点清单（manifest）原文';
COMMENT ON COLUMN checkpoint.source        IS '来源: runtime=运行时上报 / scan=产物扫描回填';
COMMENT ON COLUMN checkpoint.stale         IS '存储中已不存在（保留审计）';
COMMENT ON COLUMN checkpoint.created_at    IS '创建时间';
COMMENT ON COLUMN checkpoint.updated_at    IS '更新时间';

CREATE UNIQUE INDEX IF NOT EXISTS uq_checkpoint_job_step ON checkpoint (job_id, step);
CREATE INDEX IF NOT EXISTS idx_checkpoint_job ON checkpoint (tenant_id, job_id, step DESC);
