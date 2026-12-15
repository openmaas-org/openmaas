-- =============================================================
-- V2__create_dataset_import_task.sql
-- 用途：数据集导入任务表 dataset_import_task（由 dataset-importer 运行时执行）
-- =============================================================

CREATE TABLE dataset_import_task (
  id                BIGINT PRIMARY KEY,
  tenant_id         BIGINT       NOT NULL,
  dataset_id        BIGINT       NOT NULL,
  source            VARCHAR(16)  NOT NULL DEFAULT 'hf',
  repo_id           VARCHAR(256),
  revision          VARCHAR(64),
  status            VARCHAR(16)  NOT NULL DEFAULT 'pending',
  progress          SMALLINT     NOT NULL DEFAULT 0,
  downloaded_bytes  BIGINT       NOT NULL DEFAULT 0,
  total_bytes       BIGINT       NOT NULL DEFAULT 0,
  completed_files   INT          NOT NULL DEFAULT 0,
  total_files       INT          NOT NULL DEFAULT 0,
  output_uri        VARCHAR(512),
  error_message     TEXT,
  started_at        TIMESTAMPTZ,
  finished_at       TIMESTAMPTZ,
  created_at        TIMESTAMPTZ  NOT NULL DEFAULT now(),
  updated_at        TIMESTAMPTZ  NOT NULL DEFAULT now(),
  created_by        BIGINT,
  updated_by        BIGINT,
  deleted           SMALLINT     NOT NULL DEFAULT 0,
  version           INT          NOT NULL DEFAULT 0
);

COMMENT ON TABLE  dataset_import_task IS '数据集导入任务表：HF 数据集 → MinIO，由 dataset-importer 执行';
COMMENT ON COLUMN dataset_import_task.id               IS '主键，雪花 ID';
COMMENT ON COLUMN dataset_import_task.tenant_id        IS '租户 ID';
COMMENT ON COLUMN dataset_import_task.dataset_id       IS '逻辑引用 dataset.id';
COMMENT ON COLUMN dataset_import_task.source           IS '来源，M0 仅 hf';
COMMENT ON COLUMN dataset_import_task.repo_id          IS 'HF 数据集仓库 ID';
COMMENT ON COLUMN dataset_import_task.revision         IS '版本/分支，可空';
COMMENT ON COLUMN dataset_import_task.status           IS '状态: pending/running/succeeded/failed/cancelled';
COMMENT ON COLUMN dataset_import_task.progress         IS '进度 0-100';
COMMENT ON COLUMN dataset_import_task.downloaded_bytes IS '已上传字节数';
COMMENT ON COLUMN dataset_import_task.total_bytes      IS '总字节数';
COMMENT ON COLUMN dataset_import_task.completed_files  IS '已完成文件数';
COMMENT ON COLUMN dataset_import_task.total_files      IS '文件总数';
COMMENT ON COLUMN dataset_import_task.output_uri       IS '产物 MinIO 前缀';
COMMENT ON COLUMN dataset_import_task.error_message    IS '失败原因，可空';
COMMENT ON COLUMN dataset_import_task.started_at       IS '开始时间，可空';
COMMENT ON COLUMN dataset_import_task.finished_at      IS '结束时间，可空';
COMMENT ON COLUMN dataset_import_task.created_at       IS '创建时间';
COMMENT ON COLUMN dataset_import_task.updated_at       IS '更新时间';
COMMENT ON COLUMN dataset_import_task.created_by       IS '创建人 ID，可空';
COMMENT ON COLUMN dataset_import_task.updated_by       IS '更新人 ID，可空';
COMMENT ON COLUMN dataset_import_task.deleted          IS '软删标记: 0=正常 1=删除';
COMMENT ON COLUMN dataset_import_task.version          IS '乐观锁版本号';

CREATE INDEX idx_dataset_import_dataset ON dataset_import_task (tenant_id, dataset_id, created_at DESC);
COMMENT ON INDEX idx_dataset_import_dataset IS '按数据集查导入任务';
CREATE INDEX idx_dataset_import_status ON dataset_import_task (tenant_id, status);
COMMENT ON INDEX idx_dataset_import_status IS '按状态筛选';

-- 同一数据集同一时刻最多一个进行中任务（并发防重）
CREATE UNIQUE INDEX uq_dataset_import_active ON dataset_import_task (dataset_id)
  WHERE deleted = 0 AND status IN ('pending', 'running');
