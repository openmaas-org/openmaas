-- =============================================================
-- V1__create_compression_job.sql
-- 用途：创建模型压缩任务表 compression_job
-- 约束：source_model_id / source_artifact_id / calibration_dataset_id / output_artifact_id 为逻辑引用，不建物理 FK
-- =============================================================

CREATE TABLE compression_job (
  id                      BIGINT PRIMARY KEY,
  tenant_id               BIGINT       NOT NULL,
  name                    VARCHAR(128) NOT NULL,
  source_model_id         BIGINT,
  source_artifact_id      BIGINT,
  method                  VARCHAR(16)  NOT NULL,
  target_quant            VARCHAR(16),
  calibration_dataset_id  BIGINT,
  config_json             JSONB,
  resource_spec_json      JSONB,
  engine_job_id           VARCHAR(64),
  output_artifact_id      BIGINT,
  progress                SMALLINT     NOT NULL DEFAULT 0,
  status                  VARCHAR(16)  NOT NULL DEFAULT 'pending',
  error_message           TEXT,
  started_at              TIMESTAMPTZ,
  finished_at             TIMESTAMPTZ,
  created_at              TIMESTAMPTZ  NOT NULL DEFAULT now(),
  updated_at              TIMESTAMPTZ  NOT NULL DEFAULT now(),
  created_by              BIGINT,
  updated_by              BIGINT,
  deleted                 SMALLINT     NOT NULL DEFAULT 0,
  version                 INT          NOT NULL DEFAULT 0
);

COMMENT ON TABLE  compression_job IS '模型压缩任务表：量化/剪枝/蒸馏，产物经 artifact-service 登记';
COMMENT ON COLUMN compression_job.id                     IS '主键，雪花 ID';
COMMENT ON COLUMN compression_job.tenant_id              IS '租户 ID';
COMMENT ON COLUMN compression_job.name                   IS '任务名';
COMMENT ON COLUMN compression_job.source_model_id        IS '逻辑引用 base_model.id，可空';
COMMENT ON COLUMN compression_job.source_artifact_id     IS '逻辑引用 model_artifact.id（源制品），可空';
COMMENT ON COLUMN compression_job.method                 IS '方法: awq/gptq/prune/distill';
COMMENT ON COLUMN compression_job.target_quant           IS '目标量化: int4/int8/fp16，可空';
COMMENT ON COLUMN compression_job.calibration_dataset_id IS '逻辑引用 dataset.id（校准集），可空';
COMMENT ON COLUMN compression_job.config_json            IS '压缩参数 JSONB（bits/group_size 等）';
COMMENT ON COLUMN compression_job.resource_spec_json     IS 'GPU/节点规格 JSONB';
COMMENT ON COLUMN compression_job.engine_job_id          IS '运行时任务 ID（等价 WS taskId）';
COMMENT ON COLUMN compression_job.output_artifact_id     IS '逻辑引用 model_artifact.id（产物），成功回写';
COMMENT ON COLUMN compression_job.progress               IS '进度 0-100，默认 0';
COMMENT ON COLUMN compression_job.status                 IS '状态: pending/queued/running/succeeded/failed/cancelled，默认 pending';
COMMENT ON COLUMN compression_job.error_message          IS '失败原因，可空';
COMMENT ON COLUMN compression_job.started_at             IS '开始时间，可空';
COMMENT ON COLUMN compression_job.finished_at            IS '结束时间，可空';
COMMENT ON COLUMN compression_job.created_at             IS '创建时间，默认 now()';
COMMENT ON COLUMN compression_job.updated_at             IS '更新时间';
COMMENT ON COLUMN compression_job.created_by             IS '创建人 ID，可空';
COMMENT ON COLUMN compression_job.updated_by             IS '更新人 ID，可空';
COMMENT ON COLUMN compression_job.deleted                IS '软删标记: 0=正常 1=删除，默认 0';
COMMENT ON COLUMN compression_job.version                IS '乐观锁版本号，默认 0';

CREATE INDEX idx_compression_status ON compression_job (tenant_id, status);
COMMENT ON INDEX idx_compression_status IS '按状态筛选';
CREATE INDEX idx_compression_created ON compression_job (tenant_id, created_at DESC);
COMMENT ON INDEX idx_compression_created IS '列表排序';
CREATE INDEX idx_compression_source_model ON compression_job (source_model_id);
COMMENT ON INDEX idx_compression_source_model IS '按源基模反查';
CREATE INDEX idx_compression_source_artifact ON compression_job (source_artifact_id);
COMMENT ON INDEX idx_compression_source_artifact IS '按源制品反查';
CREATE INDEX idx_compression_output ON compression_job (output_artifact_id);
COMMENT ON INDEX idx_compression_output IS '按产物反查';
