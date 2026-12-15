-- =============================================================
-- V10__dataset_index.sql
-- 用途：数据集检索索引（倒排/BM25）任务与结果回填
-- =============================================================
ALTER TABLE dataset ADD COLUMN IF NOT EXISTS index_status VARCHAR(24);
ALTER TABLE dataset ADD COLUMN IF NOT EXISTS index_uri    VARCHAR(512);
ALTER TABLE dataset ADD COLUMN IF NOT EXISTS indexed_at   TIMESTAMPTZ;
COMMENT ON COLUMN dataset.index_status IS '检索索引状态：pending/running/succeeded/failed/skipped';
COMMENT ON COLUMN dataset.index_uri IS '索引文件 s3:// 地址';
COMMENT ON COLUMN dataset.indexed_at IS '索引构建时间';

CREATE TABLE IF NOT EXISTS dataset_index_task (
  id              BIGINT PRIMARY KEY,
  tenant_id       BIGINT       NOT NULL,
  dataset_id      BIGINT       NOT NULL,
  source_version  INT          NOT NULL DEFAULT 1,
  output_prefix   VARCHAR(512) NOT NULL,
  kind            VARCHAR(16)  NOT NULL DEFAULT 'bm25',
  status          VARCHAR(24)  NOT NULL DEFAULT 'pending',
  progress        SMALLINT     NOT NULL DEFAULT 0,
  retry_count     INT          NOT NULL DEFAULT 0,
  error_message   TEXT,
  report_json     TEXT,
  index_uri       VARCHAR(512),
  started_at      TIMESTAMPTZ,
  finished_at     TIMESTAMPTZ,
  created_at      TIMESTAMPTZ  NOT NULL DEFAULT now(),
  updated_at      TIMESTAMPTZ  NOT NULL DEFAULT now(),
  created_by      BIGINT,
  updated_by      BIGINT,
  deleted         SMALLINT     NOT NULL DEFAULT 0,
  version         INT          NOT NULL DEFAULT 0
);
COMMENT ON TABLE  dataset_index_task IS '数据集检索索引构建任务';
COMMENT ON COLUMN dataset_index_task.status IS 'pending/running/succeeded/failed/cancelled/abandoned';
COMMENT ON COLUMN dataset_index_task.kind IS '索引类型：bm25/vector';

CREATE UNIQUE INDEX IF NOT EXISTS uq_dataset_index_active
  ON dataset_index_task (dataset_id, source_version, kind)
  WHERE deleted = 0 AND status IN ('pending', 'running');
