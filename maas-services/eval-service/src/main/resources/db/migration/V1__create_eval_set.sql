-- =============================================================
-- V1__create_eval_set.sql
-- 用途：创建金标评测集表 eval_set
-- =============================================================

CREATE TABLE eval_set (
  id           BIGINT PRIMARY KEY,
  tenant_id    BIGINT       NOT NULL,
  code         VARCHAR(64)  NOT NULL,
  name         VARCHAR(128) NOT NULL,
  task_type    VARCHAR(16),
  version      INT          NOT NULL DEFAULT 1,
  row_count    INT,
  storage_uri  VARCHAR(512),
  checksum     VARCHAR(64),
  status       VARCHAR(16)  NOT NULL DEFAULT 'active',
  created_at   TIMESTAMPTZ  NOT NULL DEFAULT now(),
  updated_at   TIMESTAMPTZ  NOT NULL DEFAULT now(),
  created_by   BIGINT,
  updated_by   BIGINT,
  deleted      SMALLINT     NOT NULL DEFAULT 0
);

COMMENT ON TABLE  eval_set IS '金标评测集（golden set）；JSONL，每行 {"input":..,"expected":..}';
COMMENT ON COLUMN eval_set.id          IS '主键，雪花 ID';
COMMENT ON COLUMN eval_set.tenant_id   IS '租户 ID';
COMMENT ON COLUMN eval_set.code        IS '评测集编码；与 version 联合唯一';
COMMENT ON COLUMN eval_set.name        IS '名称';
COMMENT ON COLUMN eval_set.task_type   IS '任务类型: sft/dpo/qa，可空';
COMMENT ON COLUMN eval_set.version     IS '版本号，默认 1';
COMMENT ON COLUMN eval_set.row_count   IS '样本数（建议 50-200），可空';
COMMENT ON COLUMN eval_set.storage_uri IS 'JSONL 在 MinIO 的地址（s3://bucket/key）';
COMMENT ON COLUMN eval_set.checksum    IS '文件 sha256，可空';
COMMENT ON COLUMN eval_set.status      IS '状态: active/archived，默认 active';
COMMENT ON COLUMN eval_set.created_at  IS '创建时间，默认 now()';
COMMENT ON COLUMN eval_set.updated_at  IS '更新时间';
COMMENT ON COLUMN eval_set.created_by  IS '创建人 ID，可空';
COMMENT ON COLUMN eval_set.updated_by  IS '更新人 ID，可空';
COMMENT ON COLUMN eval_set.deleted     IS '软删标记: 0=正常 1=删除，默认 0';

CREATE UNIQUE INDEX uq_eval_set_code_version ON eval_set (tenant_id, code, version) WHERE deleted = 0;
COMMENT ON INDEX uq_eval_set_code_version IS '同租户 code+version 唯一';
CREATE INDEX idx_eval_set_status ON eval_set (tenant_id, status);
COMMENT ON INDEX idx_eval_set_status IS '按状态筛选';
