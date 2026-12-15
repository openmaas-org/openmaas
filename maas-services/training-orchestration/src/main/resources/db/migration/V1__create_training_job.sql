-- =============================================================
-- V1__create_training_job.sql
-- 用途：创建训练任务表 training_job
-- 约束：base_model_id / dataset_id 为跨服务逻辑引用，不建物理 FK
-- =============================================================

CREATE TABLE training_job (
  id                 BIGINT PRIMARY KEY,
  tenant_id          BIGINT       NOT NULL,
  name               VARCHAR(128) NOT NULL,
  base_model_id      BIGINT       NOT NULL,
  dataset_id         BIGINT       NOT NULL,
  method             VARCHAR(16)  NOT NULL,
  config_json        JSONB,
  priority           INT          NOT NULL DEFAULT 0,
  resource_pool      VARCHAR(64),
  gpu_type           VARCHAR(32),
  gpu_count          INT,
  node_count         INT,
  schedule_task_id   BIGINT,
  engine_job_id      VARCHAR(64),
  output_artifact_id BIGINT,
  progress           SMALLINT     NOT NULL DEFAULT 0,
  metrics_json       JSONB,
  retry_count        INT          NOT NULL DEFAULT 0,
  status             VARCHAR(16)  NOT NULL DEFAULT 'pending',
  error_code         VARCHAR(32),
  error_message      TEXT,
  submitted_at       TIMESTAMPTZ,
  started_at         TIMESTAMPTZ,
  finished_at        TIMESTAMPTZ,
  created_at         TIMESTAMPTZ  NOT NULL DEFAULT now(),
  updated_at         TIMESTAMPTZ  NOT NULL DEFAULT now(),
  created_by         BIGINT,
  updated_by         BIGINT,
  deleted            SMALLINT     NOT NULL DEFAULT 0,
  version            INT          NOT NULL DEFAULT 0
);

COMMENT ON TABLE  training_job IS '训练任务表；记录编排与执行状态，是训练状态的事实来源';
COMMENT ON COLUMN training_job.id                 IS '主键，雪花 ID';
COMMENT ON COLUMN training_job.tenant_id          IS '租户 ID，所有查询强制过滤';
COMMENT ON COLUMN training_job.name               IS '任务名';
COMMENT ON COLUMN training_job.base_model_id      IS '逻辑引用 base_model.id（跨服务，不建 FK）';
COMMENT ON COLUMN training_job.dataset_id         IS '逻辑引用 dataset.id（跨服务，不建 FK）';
COMMENT ON COLUMN training_job.method             IS '训练方法: lora/qlora/full/dpo/pretrain';
COMMENT ON COLUMN training_job.config_json        IS '超参 JSONB（lr/epochs/batch/lora_rank 等）';
COMMENT ON COLUMN training_job.priority           IS '优先级，越大越高，默认 0';
COMMENT ON COLUMN training_job.resource_pool      IS 'GPU 资源池，可空';
COMMENT ON COLUMN training_job.gpu_type           IS 'GPU 型号，可空';
COMMENT ON COLUMN training_job.gpu_count          IS 'GPU 卡数，可空';
COMMENT ON COLUMN training_job.node_count         IS '节点数，可空';
COMMENT ON COLUMN training_job.schedule_task_id   IS '逻辑引用 schedule_task.id，可空';
COMMENT ON COLUMN training_job.engine_job_id      IS 'Python 引擎任务 ID（等价 WS taskId）';
COMMENT ON COLUMN training_job.output_artifact_id IS '逻辑引用 model_artifact.id（产物），成功回写';
COMMENT ON COLUMN training_job.progress           IS '进度 0-100，由 WS TASK_PROGRESS 回写';
COMMENT ON COLUMN training_job.metrics_json       IS '指标快照 JSONB（loss/bleu 等）';
COMMENT ON COLUMN training_job.retry_count        IS '重试次数，默认 0';
COMMENT ON COLUMN training_job.status             IS '状态: pending/queued/running/succeeded/failed/cancelled，默认 pending';
COMMENT ON COLUMN training_job.error_code         IS '失败错误码，可空';
COMMENT ON COLUMN training_job.error_message      IS '失败原因，可空';
COMMENT ON COLUMN training_job.submitted_at       IS '提交时间';
COMMENT ON COLUMN training_job.started_at         IS '开始时间';
COMMENT ON COLUMN training_job.finished_at        IS '结束时间';
COMMENT ON COLUMN training_job.created_at         IS '创建时间，默认 now()';
COMMENT ON COLUMN training_job.updated_at         IS '更新时间';
COMMENT ON COLUMN training_job.created_by         IS '创建人 ID，可空';
COMMENT ON COLUMN training_job.updated_by         IS '更新人 ID，可空';
COMMENT ON COLUMN training_job.deleted            IS '软删标记: 0=正常 1=删除，默认 0';
COMMENT ON COLUMN training_job.version            IS '乐观锁版本号，MyBatis-Plus @Version，默认 0';

CREATE INDEX idx_training_job_status ON training_job (tenant_id, status);
COMMENT ON INDEX idx_training_job_status IS '按状态筛选/调度';
CREATE INDEX idx_training_job_created ON training_job (tenant_id, created_at DESC);
COMMENT ON INDEX idx_training_job_created IS '列表默认排序';
CREATE INDEX idx_training_job_priority ON training_job (tenant_id, priority DESC, created_at);
COMMENT ON INDEX idx_training_job_priority IS '调度队列取队首';
CREATE INDEX idx_training_job_base_model ON training_job (base_model_id);
COMMENT ON INDEX idx_training_job_base_model IS '按基模反查';
CREATE INDEX idx_training_job_dataset ON training_job (dataset_id);
COMMENT ON INDEX idx_training_job_dataset IS '按数据集反查';
CREATE INDEX idx_training_job_artifact ON training_job (output_artifact_id);
COMMENT ON INDEX idx_training_job_artifact IS '按产物反查';
CREATE INDEX idx_training_job_schedule ON training_job (schedule_task_id);
COMMENT ON INDEX idx_training_job_schedule IS '按调度任务反查';
CREATE INDEX idx_training_job_engine ON training_job (engine_job_id);
COMMENT ON INDEX idx_training_job_engine IS '按引擎任务反查';
