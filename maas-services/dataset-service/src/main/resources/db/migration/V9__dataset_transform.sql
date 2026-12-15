-- =============================================================
-- V9__dataset_transform.sql
-- 用途：数据集派生处理任务（dataset-transformer 产出派生新版本）
-- =============================================================
CREATE TABLE IF NOT EXISTS dataset_transform_task (
  id               BIGINT PRIMARY KEY,
  tenant_id        BIGINT       NOT NULL,
  dataset_id       BIGINT       NOT NULL,
  source_version   INT          NOT NULL DEFAULT 1,
  output_prefix    VARCHAR(512) NOT NULL,
  ops_json         TEXT,
  status           VARCHAR(24)  NOT NULL DEFAULT 'pending',
  progress         SMALLINT     NOT NULL DEFAULT 0,
  retry_count      INT          NOT NULL DEFAULT 0,
  error_message    TEXT,
  report_json      TEXT,
  derived_dataset_id BIGINT,
  started_at       TIMESTAMPTZ,
  finished_at      TIMESTAMPTZ,
  created_at       TIMESTAMPTZ  NOT NULL DEFAULT now(),
  updated_at       TIMESTAMPTZ  NOT NULL DEFAULT now(),
  created_by       BIGINT,
  updated_by       BIGINT,
  deleted          SMALLINT     NOT NULL DEFAULT 0,
  version          INT          NOT NULL DEFAULT 0
);
COMMENT ON TABLE  dataset_transform_task IS '数据集派生处理任务（解压/转换/去重/脱敏/split）';
COMMENT ON COLUMN dataset_transform_task.status IS 'pending/running/succeeded/failed/cancelled/abandoned';
COMMENT ON COLUMN dataset_transform_task.ops_json IS '操作列表 JSON';
COMMENT ON COLUMN dataset_transform_task.output_prefix IS '派生输出前缀 s3://bucket/prefix/';
COMMENT ON COLUMN dataset_transform_task.derived_dataset_id IS '产出的派生数据集版本 ID';

CREATE UNIQUE INDEX IF NOT EXISTS uq_dataset_transform_active
  ON dataset_transform_task (dataset_id, source_version)
  WHERE deleted = 0 AND status IN ('pending', 'running');

CREATE INDEX IF NOT EXISTS idx_dataset_transform_model
  ON dataset_transform_task (dataset_id, created_at DESC)
  WHERE deleted = 0;
