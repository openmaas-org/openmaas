-- CompressionPlan：压缩方案定义 + 单节点/线性执行记录。
CREATE TABLE compression_plan (
  id                BIGINT PRIMARY KEY,
  tenant_id         BIGINT       NOT NULL,
  name              VARCHAR(128) NOT NULL,
  status            VARCHAR(16)  NOT NULL,
  template_id       VARCHAR(64),
  profile_ref       VARCHAR(32),
  profile_snapshot  JSONB,
  profile_hash      VARCHAR(64),
  inputs_json       JSONB,
  plan_hash         VARCHAR(64),
  revision          INT          NOT NULL DEFAULT 1,
  created_by        BIGINT,
  created_at        TIMESTAMPTZ  NOT NULL DEFAULT now(),
  updated_at        TIMESTAMPTZ  NOT NULL DEFAULT now(),
  deleted           SMALLINT     NOT NULL DEFAULT 0,
  version           INT          NOT NULL DEFAULT 0
);
CREATE INDEX idx_plan_tenant_created ON compression_plan (tenant_id, created_at DESC);
CREATE INDEX idx_plan_hash ON compression_plan (tenant_id, plan_hash);
COMMENT ON TABLE compression_plan IS '压缩方案定义：单节点/线性/DAG 的统一模型';
COMMENT ON COLUMN compression_plan.status IS 'draft/validated/running/succeeded/failed/cancelled/archived';
COMMENT ON COLUMN compression_plan.profile_snapshot IS '门禁 profile 完整快照，创建时锁定';
COMMENT ON COLUMN compression_plan.profile_hash IS 'profile 快照哈希';
COMMENT ON COLUMN compression_plan.inputs_json IS '方案输入：源、校准集等';
COMMENT ON COLUMN compression_plan.plan_hash IS '方案定义哈希';

CREATE TABLE compression_plan_step (
  id              BIGINT PRIMARY KEY,
  tenant_id       BIGINT       NOT NULL,
  plan_id         BIGINT       NOT NULL,
  step_key        VARCHAR(64)  NOT NULL,
  step_type       VARCHAR(16)  NOT NULL,
  subtype         VARCHAR(32),
  display_name    VARCHAR(128),
  params_json     JSONB,
  inputs_json     JSONB,
  outputs_schema  JSONB,
  created_at      TIMESTAMPTZ  NOT NULL DEFAULT now()
);
CREATE UNIQUE INDEX uq_plan_step_key ON compression_plan_step (tenant_id, plan_id, step_key);
COMMENT ON TABLE compression_plan_step IS '方案原子步骤定义';
COMMENT ON COLUMN compression_plan_step.step_type IS 'DATA_PREPARE/TRANSFORM/EVALUATE/GATE/REGISTER';

CREATE TABLE compression_plan_edge (
  id            BIGINT PRIMARY KEY,
  tenant_id     BIGINT      NOT NULL,
  plan_id       BIGINT      NOT NULL,
  from_step_id  BIGINT      NOT NULL,
  to_step_id    BIGINT      NOT NULL,
  condition     VARCHAR(16) NOT NULL DEFAULT 'always',
  created_at    TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE UNIQUE INDEX uq_plan_edge ON compression_plan_edge (tenant_id, plan_id, from_step_id, to_step_id, condition);
COMMENT ON TABLE compression_plan_edge IS '方案步骤依赖；condition=always/pass/fail/conditional';

CREATE TABLE compression_plan_run (
  id            BIGINT PRIMARY KEY,
  tenant_id     BIGINT      NOT NULL,
  plan_id       BIGINT      NOT NULL,
  status        VARCHAR(16) NOT NULL,
  profile_hash  VARCHAR(64),
  triggered_by  BIGINT,
  started_at    TIMESTAMPTZ,
  finished_at   TIMESTAMPTZ,
  error_message TEXT,
  created_at    TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX idx_plan_run_plan ON compression_plan_run (tenant_id, plan_id, created_at DESC);
COMMENT ON TABLE compression_plan_run IS '方案执行实例';
COMMENT ON COLUMN compression_plan_run.status IS 'pending/running/succeeded/failed/cancelled';

CREATE TABLE compression_step_run (
  id              BIGINT PRIMARY KEY,
  tenant_id       BIGINT      NOT NULL,
  run_id          BIGINT      NOT NULL,
  step_id         BIGINT      NOT NULL,
  status          VARCHAR(16) NOT NULL,
  attempt         INT         NOT NULL DEFAULT 0,
  progress        INT         NOT NULL DEFAULT 0,
  job_id          BIGINT,
  outputs_json    JSONB,
  metrics_json    JSONB,
  error_message   TEXT,
  started_at      TIMESTAMPTZ,
  finished_at     TIMESTAMPTZ,
  created_at      TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX idx_step_run_run ON compression_step_run (tenant_id, run_id, id);
COMMENT ON TABLE compression_step_run IS '方案单步执行；TRANSFORM 通过 job_id 关联 compression_job';
COMMENT ON COLUMN compression_step_run.status IS 'pending/queued/running/succeeded/failed/skipped/cancelled';

ALTER TABLE compression_job ADD COLUMN plan_id BIGINT;
ALTER TABLE compression_job ADD COLUMN plan_run_id BIGINT;
ALTER TABLE compression_job ADD COLUMN plan_step_run_id BIGINT;
CREATE INDEX idx_compression_plan ON compression_job (tenant_id, plan_id);
COMMENT ON COLUMN compression_job.plan_id IS '所属压缩方案，可空（兼容旧任务）';
COMMENT ON COLUMN compression_job.plan_run_id IS '所属方案执行实例，可空';
COMMENT ON COLUMN compression_job.plan_step_run_id IS '所属方案步骤执行，可空';
