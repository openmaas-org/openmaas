-- =============================================================
-- V1__create_model_artifact.sql
-- 用途：创建模型制品表 model_artifact
-- 约束：base_model_id / source_job_id 为逻辑引用（跨服务，不建 FK）；parent_artifact_id 自引用
-- =============================================================

CREATE TABLE model_artifact (
  id                  BIGINT PRIMARY KEY,
  tenant_id           BIGINT       NOT NULL,
  name                VARCHAR(128) NOT NULL,
  artifact_type       VARCHAR(16)  NOT NULL,
  source_type         VARCHAR(16)  NOT NULL,
  source_job_id       BIGINT,
  base_model_id       BIGINT,
  parent_artifact_id  BIGINT,
  storage_uri         VARCHAR(512) NOT NULL,
  format              VARCHAR(16),
  size_bytes          BIGINT,
  checksum            VARCHAR(64),
  source_hash         VARCHAR(64),
  stage               VARCHAR(16)  NOT NULL DEFAULT 'DEV',
  eval_summary_json   JSONB,
  metrics_json        JSONB,
  status              VARCHAR(16)  NOT NULL DEFAULT 'registered',
  description         TEXT,
  created_at          TIMESTAMPTZ  NOT NULL DEFAULT now(),
  updated_at          TIMESTAMPTZ  NOT NULL DEFAULT now(),
  created_by          BIGINT,
  updated_by          BIGINT,
  deleted             SMALLINT     NOT NULL DEFAULT 0,
  version             INT          NOT NULL DEFAULT 0
);

COMMENT ON TABLE  model_artifact IS '模型制品表；训练/压缩产物登记与阶段晋级，是「训练→制品」闭环的落点';
COMMENT ON COLUMN model_artifact.id                 IS '主键，雪花 ID';
COMMENT ON COLUMN model_artifact.tenant_id          IS '租户 ID，所有查询强制过滤';
COMMENT ON COLUMN model_artifact.name               IS '制品名';
COMMENT ON COLUMN model_artifact.artifact_type      IS '类型: adapter/fused/quantized/merged/base_copy';
COMMENT ON COLUMN model_artifact.source_type        IS '来源类型: training/compression/import';
COMMENT ON COLUMN model_artifact.source_job_id      IS '逻辑引用来源任务 ID（多态，无 FK）';
COMMENT ON COLUMN model_artifact.base_model_id      IS '逻辑引用 base_model.id（跨服务，无 FK）';
COMMENT ON COLUMN model_artifact.parent_artifact_id IS '自引用，血缘父制品，可空';
COMMENT ON COLUMN model_artifact.storage_uri        IS '制品在 MinIO 的存储前缀/地址';
COMMENT ON COLUMN model_artifact.format             IS '格式: safetensors/gguf/bin/json（json 为 M0 dry-run 占位）';
COMMENT ON COLUMN model_artifact.size_bytes         IS '制品体积（字节）';
COMMENT ON COLUMN model_artifact.checksum           IS '制品校验和（sha256）';
COMMENT ON COLUMN model_artifact.source_hash        IS '来源指纹（基座+数据+超参哈希），可空';
COMMENT ON COLUMN model_artifact.stage              IS '晋级阶段: DEV/STAGING/PROD，默认 DEV';
COMMENT ON COLUMN model_artifact.eval_summary_json  IS '最近一次评测摘要 JSONB，可空';
COMMENT ON COLUMN model_artifact.metrics_json       IS '训练指标/超参快照 JSONB，可空';
COMMENT ON COLUMN model_artifact.status             IS '状态: registered/available/deprecated/deleted，默认 registered';
COMMENT ON COLUMN model_artifact.description        IS '描述，可空';
COMMENT ON COLUMN model_artifact.created_at         IS '创建时间，默认 now()';
COMMENT ON COLUMN model_artifact.updated_at         IS '更新时间';
COMMENT ON COLUMN model_artifact.created_by         IS '创建人 ID，可空';
COMMENT ON COLUMN model_artifact.updated_by         IS '更新人 ID，可空';
COMMENT ON COLUMN model_artifact.deleted            IS '软删标记: 0=正常 1=删除，默认 0';
COMMENT ON COLUMN model_artifact.version            IS '乐观锁版本号，MyBatis-Plus @Version，默认 0';

CREATE INDEX idx_artifact_type ON model_artifact (tenant_id, artifact_type);
COMMENT ON INDEX idx_artifact_type IS '按类型筛选';
CREATE INDEX idx_artifact_stage ON model_artifact (tenant_id, stage);
COMMENT ON INDEX idx_artifact_stage IS '按阶段筛选';
CREATE INDEX idx_artifact_status ON model_artifact (tenant_id, status);
COMMENT ON INDEX idx_artifact_status IS '按状态筛选';
CREATE INDEX idx_artifact_source ON model_artifact (source_type, source_job_id);
COMMENT ON INDEX idx_artifact_source IS '按来源任务多态反查';
CREATE INDEX idx_artifact_base_model ON model_artifact (base_model_id);
COMMENT ON INDEX idx_artifact_base_model IS '按基模反查';
CREATE INDEX idx_artifact_parent ON model_artifact (parent_artifact_id);
COMMENT ON INDEX idx_artifact_parent IS '血缘父制品反查';
CREATE INDEX idx_artifact_checksum ON model_artifact (checksum);
COMMENT ON INDEX idx_artifact_checksum IS '按校验和去重';
