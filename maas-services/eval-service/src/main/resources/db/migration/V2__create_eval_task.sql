-- =============================================================
-- V2__create_eval_task.sql
-- 用途：创建评测任务表 eval_task
-- 约束：artifact_id / inference_instance_id / eval_set_id 为逻辑引用，不建物理 FK
-- =============================================================

CREATE TABLE eval_task (
  id                     BIGINT PRIMARY KEY,
  tenant_id              BIGINT       NOT NULL,
  name                   VARCHAR(128) NOT NULL,
  artifact_id            BIGINT       NOT NULL,
  inference_instance_id  BIGINT,
  eval_set_id            BIGINT       NOT NULL,
  eval_type              VARCHAR(16)  NOT NULL DEFAULT 'auto',
  metrics_config_json    JSONB,
  metrics_result_json    JSONB,
  score                  NUMERIC(10,4),
  gate_passed            BOOLEAN,
  result_uri             VARCHAR(512),
  engine_job_id          VARCHAR(64),
  status                 VARCHAR(16)  NOT NULL DEFAULT 'pending',
  error_message          TEXT,
  started_at             TIMESTAMPTZ,
  finished_at            TIMESTAMPTZ,
  created_at             TIMESTAMPTZ  NOT NULL DEFAULT now(),
  updated_at             TIMESTAMPTZ  NOT NULL DEFAULT now(),
  created_by             BIGINT,
  updated_by             BIGINT,
  deleted                SMALLINT     NOT NULL DEFAULT 0,
  version                INT          NOT NULL DEFAULT 0
);

COMMENT ON TABLE  eval_task IS '评测任务表；调用推理 endpoint 对金标集打分并产出门禁结果';
COMMENT ON COLUMN eval_task.id                    IS '主键，雪花 ID';
COMMENT ON COLUMN eval_task.tenant_id             IS '租户 ID';
COMMENT ON COLUMN eval_task.name                  IS '任务名';
COMMENT ON COLUMN eval_task.artifact_id           IS '逻辑引用 model_artifact.id（被测模型）';
COMMENT ON COLUMN eval_task.inference_instance_id IS '逻辑引用 inference_instance.id（在线评测 endpoint），可空';
COMMENT ON COLUMN eval_task.eval_set_id           IS '逻辑引用 eval_set.id（金标集）';
COMMENT ON COLUMN eval_task.eval_type             IS '评测类型: auto/human/ab/regression，默认 auto';
COMMENT ON COLUMN eval_task.metrics_config_json   IS '评测配置 JSONB: {method,threshold}';
COMMENT ON COLUMN eval_task.metrics_result_json   IS '评测结果明细 JSONB';
COMMENT ON COLUMN eval_task.score                 IS '总分（0-1），可空';
COMMENT ON COLUMN eval_task.gate_passed           IS '门禁是否通过，可空';
COMMENT ON COLUMN eval_task.result_uri            IS '明细报告路径，可空';
COMMENT ON COLUMN eval_task.engine_job_id         IS '引擎任务 ID，可空';
COMMENT ON COLUMN eval_task.status                IS '状态: pending/running/succeeded/failed/cancelled，默认 pending';
COMMENT ON COLUMN eval_task.error_message         IS '失败原因，可空';
COMMENT ON COLUMN eval_task.started_at            IS '开始时间，可空';
COMMENT ON COLUMN eval_task.finished_at           IS '结束时间，可空';
COMMENT ON COLUMN eval_task.created_at            IS '创建时间，默认 now()';
COMMENT ON COLUMN eval_task.updated_at            IS '更新时间';
COMMENT ON COLUMN eval_task.created_by            IS '创建人 ID，可空';
COMMENT ON COLUMN eval_task.updated_by            IS '更新人 ID，可空';
COMMENT ON COLUMN eval_task.deleted               IS '软删标记: 0=正常 1=删除，默认 0';
COMMENT ON COLUMN eval_task.version               IS '乐观锁版本号，默认 0';

CREATE INDEX idx_eval_task_status ON eval_task (tenant_id, status);
COMMENT ON INDEX idx_eval_task_status IS '按状态查询';
CREATE INDEX idx_eval_task_created ON eval_task (tenant_id, created_at DESC);
COMMENT ON INDEX idx_eval_task_created IS '列表排序';
CREATE INDEX idx_eval_task_artifact ON eval_task (artifact_id);
COMMENT ON INDEX idx_eval_task_artifact IS '按制品反查';
CREATE INDEX idx_eval_task_eval_set ON eval_task (eval_set_id);
COMMENT ON INDEX idx_eval_task_eval_set IS '按金标集反查';

CREATE TABLE eval_result (
  id             BIGINT PRIMARY KEY,
  tenant_id      BIGINT       NOT NULL,
  artifact_id    BIGINT,
  eval_set_id    BIGINT,
  eval_type      VARCHAR(16),
  score          NUMERIC(10,4),
  metrics_json   JSONB,
  passed         BOOLEAN,
  detail_uri     VARCHAR(512),
  status         VARCHAR(16)  NOT NULL DEFAULT 'pending',
  ran_at         TIMESTAMPTZ,
  error_message  TEXT,
  created_at     TIMESTAMPTZ  NOT NULL DEFAULT now(),
  updated_at     TIMESTAMPTZ  NOT NULL DEFAULT now(),
  created_by     BIGINT,
  updated_by     BIGINT,
  deleted        SMALLINT     NOT NULL DEFAULT 0
);

COMMENT ON TABLE  eval_result IS '轻量评测结果表；供 model_artifact.eval_summary_json 回写与查询';
COMMENT ON COLUMN eval_result.id            IS '主键，雪花 ID';
COMMENT ON COLUMN eval_result.tenant_id     IS '租户 ID';
COMMENT ON COLUMN eval_result.artifact_id   IS '逻辑引用 model_artifact.id';
COMMENT ON COLUMN eval_result.eval_set_id   IS '逻辑引用 eval_set.id';
COMMENT ON COLUMN eval_result.eval_type     IS '评测类型: auto/golden/regression/human';
COMMENT ON COLUMN eval_result.score         IS '总分（0-1）';
COMMENT ON COLUMN eval_result.metrics_json  IS '指标明细 JSONB';
COMMENT ON COLUMN eval_result.passed        IS '是否通过门禁阈值';
COMMENT ON COLUMN eval_result.detail_uri    IS '明细报告路径，可空';
COMMENT ON COLUMN eval_result.status        IS '状态: pending/running/succeeded/failed';
COMMENT ON COLUMN eval_result.ran_at        IS '执行时间，可空';
COMMENT ON COLUMN eval_result.error_message IS '失败原因，可空';
COMMENT ON COLUMN eval_result.created_at    IS '创建时间，默认 now()';
COMMENT ON COLUMN eval_result.updated_at    IS '更新时间';
COMMENT ON COLUMN eval_result.created_by    IS '创建人 ID，可空';
COMMENT ON COLUMN eval_result.updated_by    IS '更新人 ID，可空';
COMMENT ON COLUMN eval_result.deleted       IS '软删标记: 0=正常 1=删除，默认 0';

CREATE INDEX idx_eval_result_artifact ON eval_result (tenant_id, artifact_id);
COMMENT ON INDEX idx_eval_result_artifact IS '按制品查询结果';
CREATE INDEX idx_eval_result_status ON eval_result (tenant_id, status);
COMMENT ON INDEX idx_eval_result_status IS '按状态查询';
CREATE INDEX idx_eval_result_set ON eval_result (eval_set_id);
COMMENT ON INDEX idx_eval_result_set IS '按金标集反查';
