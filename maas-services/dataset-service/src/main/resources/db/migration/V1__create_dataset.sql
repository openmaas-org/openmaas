-- =============================================================
-- V1__create_dataset.sql
-- 用途：创建数据集表 dataset
-- 说明：MVP 单版本内联（version + is_latest 直接存本表），多版本血缘 Phase 2 再拆 dataset_version
-- 约束：跨服务仅存逻辑引用，不建跨服务物理 FK
-- =============================================================

CREATE TABLE dataset (
  id                       BIGINT PRIMARY KEY,
  tenant_id                BIGINT       NOT NULL,
  name                     VARCHAR(128) NOT NULL,
  task_type                VARCHAR(16),
  modality                 VARCHAR(16),
  format                   VARCHAR(16),
  schema_json              JSONB,
  version                  INT          NOT NULL DEFAULT 1,
  is_latest                BOOLEAN      NOT NULL DEFAULT true,
  storage_uri              VARCHAR(512),
  row_count                BIGINT,
  size_bytes               BIGINT,
  checksum                 VARCHAR(64),
  label_studio_project_id  BIGINT,
  annotation_status        VARCHAR(16),
  status                   VARCHAR(16)  NOT NULL DEFAULT 'created',
  origin                   VARCHAR(16),
  description              TEXT,
  created_at               TIMESTAMPTZ  NOT NULL DEFAULT now(),
  updated_at               TIMESTAMPTZ  NOT NULL DEFAULT now(),
  created_by               BIGINT,
  updated_by               BIGINT,
  deleted                  SMALLINT     NOT NULL DEFAULT 0
);

COMMENT ON TABLE  dataset IS '数据集元信息表；记录数据描述与 MinIO 落盘信息，不存数据文件本身';
COMMENT ON COLUMN dataset.id                      IS '主键，雪花 ID';
COMMENT ON COLUMN dataset.tenant_id               IS '租户 ID；私有化单租户默认 0；所有查询强制过滤';
COMMENT ON COLUMN dataset.name                    IS '数据集名；与 version 联合唯一';
COMMENT ON COLUMN dataset.task_type               IS '任务类型: sft/dpo/pretrain/rm，可空';
COMMENT ON COLUMN dataset.modality                IS '模态: text/image/multi，MVP 仅 text，可空';
COMMENT ON COLUMN dataset.format                  IS '文件格式: jsonl/csv/parquet，可空';
COMMENT ON COLUMN dataset.schema_json             IS '数据字段 schema 定义（JSONB），可空';
COMMENT ON COLUMN dataset.version                 IS '数据版本号，默认 1；与 name 联合唯一（注：本表 version 为业务版本，非乐观锁）';
COMMENT ON COLUMN dataset.is_latest               IS '是否最新版本，默认 true';
COMMENT ON COLUMN dataset.storage_uri             IS '数据在 MinIO 的存储地址，形如 s3://maas-datasets/datasets/tenant-0/{id}/v1/xxx.jsonl；上传后回写';
COMMENT ON COLUMN dataset.row_count               IS '样本行数，校验后回写';
COMMENT ON COLUMN dataset.size_bytes              IS '数据体积（字节），上传后回写';
COMMENT ON COLUMN dataset.checksum                IS '数据文件 sha256 校验和';
COMMENT ON COLUMN dataset.label_studio_project_id IS 'LabelStudio 项目 ID（逻辑引用），可空';
COMMENT ON COLUMN dataset.annotation_status       IS '标注状态: none/annotating/completed，可空';
COMMENT ON COLUMN dataset.status                  IS '状态: created/uploading/available/validating/invalid/archived，默认 created';
COMMENT ON COLUMN dataset.origin                  IS '来源: upload/labelstudio/import，可空';
COMMENT ON COLUMN dataset.description             IS '描述，可空';
COMMENT ON COLUMN dataset.created_at              IS '创建时间，默认 now()';
COMMENT ON COLUMN dataset.updated_at              IS '更新时间，随更新刷新';
COMMENT ON COLUMN dataset.created_by              IS '创建人 ID，可空';
COMMENT ON COLUMN dataset.updated_by              IS '更新人 ID，可空';
COMMENT ON COLUMN dataset.deleted                 IS '软删标记: 0=正常 1=删除，默认 0';

CREATE UNIQUE INDEX uq_dataset_name_version ON dataset (tenant_id, name, version) WHERE deleted = 0;
COMMENT ON INDEX uq_dataset_name_version IS '唯一约束：同租户下 名称+版本 唯一（排除软删）';
CREATE INDEX idx_dataset_task_type ON dataset (tenant_id, task_type);
COMMENT ON INDEX idx_dataset_task_type IS '按任务类型筛选';
CREATE INDEX idx_dataset_status ON dataset (tenant_id, status);
COMMENT ON INDEX idx_dataset_status IS '按状态筛选';
CREATE INDEX idx_dataset_latest ON dataset (tenant_id, is_latest) WHERE deleted = 0;
COMMENT ON INDEX idx_dataset_latest IS '查最新版本';
CREATE INDEX idx_dataset_labelstudio ON dataset (label_studio_project_id);
COMMENT ON INDEX idx_dataset_labelstudio IS '按 LabelStudio 项目反查';
