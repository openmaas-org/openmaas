-- =============================================================
-- V12__dataset_subset.sql
-- 用途：数据集子集（训练/验证/测试/自定义）划分定义与管理。
-- 说明：子集为版本内的命名划分；支持比例/目录/手工策略；可选物化到存储。
-- =============================================================
CREATE TABLE IF NOT EXISTS dataset_subset (
  id               BIGINT PRIMARY KEY,
  tenant_id        BIGINT       NOT NULL,
  dataset_id       BIGINT       NOT NULL,
  dataset_version  INT          NOT NULL,
  name             VARCHAR(64)  NOT NULL,
  kind             VARCHAR(16)  NOT NULL,
  strategy         VARCHAR(16)  NOT NULL,
  selection_json   TEXT,
  ratio            NUMERIC(6,4),
  sample_count     BIGINT,
  file_count       BIGINT,
  size_bytes       BIGINT,
  status           VARCHAR(16)  NOT NULL DEFAULT 'defined',
  materialized_uri VARCHAR(512),
  created_at       TIMESTAMPTZ  NOT NULL DEFAULT now(),
  updated_at       TIMESTAMPTZ  NOT NULL DEFAULT now(),
  created_by       BIGINT,
  updated_by       BIGINT,
  deleted          SMALLINT     NOT NULL DEFAULT 0,
  version          INT          NOT NULL DEFAULT 0
);
COMMENT ON TABLE dataset_subset IS '数据集子集（train/val/test/自定义）：划分定义与可选物化';
COMMENT ON COLUMN dataset_subset.dataset_id IS '所属数据集 ID';
COMMENT ON COLUMN dataset_subset.dataset_version IS '所属数据集版本（dataset.version）';
COMMENT ON COLUMN dataset_subset.name IS '子集名称（train/val/test 或自定义）';
COMMENT ON COLUMN dataset_subset.kind IS '子集类型：train/val/test/custom';
COMMENT ON COLUMN dataset_subset.strategy IS '划分策略：ratio（按比例）/directory（按目录）/manual（手工规则）';
COMMENT ON COLUMN dataset_subset.selection_json IS '划分规则 JSON（比例/目录/过滤等）';
COMMENT ON COLUMN dataset_subset.ratio IS '目标占比（strategy=ratio 时，0~1）';
COMMENT ON COLUMN dataset_subset.sample_count IS '样本数（预估或物化统计）';
COMMENT ON COLUMN dataset_subset.file_count IS '文件数（预估或物化统计）';
COMMENT ON COLUMN dataset_subset.size_bytes IS '字节数（预估或物化统计）';
COMMENT ON COLUMN dataset_subset.status IS '状态：defined（已定义）/materialized（已物化）';
COMMENT ON COLUMN dataset_subset.materialized_uri IS '物化输出前缀（s3://，生成派生版本时写入）';
COMMENT ON COLUMN dataset_subset.deleted IS '逻辑删除：0 正常 / 1 删除';
COMMENT ON COLUMN dataset_subset.version IS '乐观锁版本';

CREATE UNIQUE INDEX IF NOT EXISTS uq_dataset_subset_active
  ON dataset_subset (tenant_id, dataset_id, dataset_version, name) WHERE deleted = 0;
COMMENT ON INDEX uq_dataset_subset_active IS '同一数据集版本内子集名唯一';

CREATE INDEX IF NOT EXISTS idx_dataset_subset_dataset
  ON dataset_subset (tenant_id, dataset_id, dataset_version) WHERE deleted = 0;
COMMENT ON INDEX idx_dataset_subset_dataset IS '按数据集+版本查询子集';
