-- =============================================================
-- V1__create_pipeline_run.sql
-- 用途：流水线运行主表
-- =============================================================

CREATE TABLE pipeline_run (
    id                    BIGSERIAL PRIMARY KEY,
    tenant_id             BIGINT       NOT NULL,
    run_id                VARCHAR(64)  NOT NULL,
    name                  VARCHAR(128) NOT NULL,
    path_type             VARCHAR(32)  NOT NULL,
    template_key          VARCHAR(64),
    status                VARCHAR(32)  NOT NULL,
    preflight_status      VARCHAR(16),
    preflight_snapshot_id BIGINT,
    current_stage         VARCHAR(32),
    base_model_id         BIGINT,
    dataset_id            BIGINT,
    artifact_id           BIGINT,
    endpoint_id           BIGINT,
    config_json           JSONB,
    cost_estimate_json    JSONB,
    cost_actual_json      JSONB,
    created_by            BIGINT,
    retry_count           INT          NOT NULL DEFAULT 0,
    max_retry             INT          NOT NULL DEFAULT 3,
    lease_attempt         INT          NOT NULL DEFAULT 0,
    max_lease_attempts    INT          NOT NULL DEFAULT 10,
    cancel_requested      BOOLEAN      NOT NULL DEFAULT false,
    priority              INT          NOT NULL DEFAULT 0,
    available_at          TIMESTAMPTZ  NOT NULL DEFAULT now(),
    lease_owner           VARCHAR(128),
    lease_until           TIMESTAMPTZ,
    heartbeat_at          TIMESTAMPTZ,
    started_at            TIMESTAMPTZ,
    finished_at           TIMESTAMPTZ,
    error_code            VARCHAR(64),
    error_message         TEXT,
    version               BIGINT       NOT NULL DEFAULT 0,
    created_at            TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at            TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT uk_pipeline_run_tenant_run UNIQUE (tenant_id, run_id)
);

COMMENT ON TABLE pipeline_run IS 'AI 训推流水线运行';
COMMENT ON COLUMN pipeline_run.tenant_id IS '租户 ID';
COMMENT ON COLUMN pipeline_run.run_id IS '对外运行 ID（幂等键）';
COMMENT ON COLUMN pipeline_run.name IS '可读运行名称';
COMMENT ON COLUMN pipeline_run.path_type IS '路径类型：TRAIN_DEPLOY/TRAIN_ONLY/DEPLOY_ARTIFACT/DEPLOY_BASE';
COMMENT ON COLUMN pipeline_run.template_key IS '模板键';
COMMENT ON COLUMN pipeline_run.status IS '运行状态';
COMMENT ON COLUMN pipeline_run.preflight_status IS '预检状态：PASS/WARN/BLOCK';
COMMENT ON COLUMN pipeline_run.preflight_snapshot_id IS '当前启动引用的预检快照 ID';
COMMENT ON COLUMN pipeline_run.current_stage IS '当前阶段';
COMMENT ON COLUMN pipeline_run.base_model_id IS '基座模型 ID';
COMMENT ON COLUMN pipeline_run.dataset_id IS '数据集 ID';
COMMENT ON COLUMN pipeline_run.artifact_id IS '模型制品 ID';
COMMENT ON COLUMN pipeline_run.endpoint_id IS '推理端点 ID';
COMMENT ON COLUMN pipeline_run.config_json IS '运行配置快照';
COMMENT ON COLUMN pipeline_run.cost_estimate_json IS '预估成本';
COMMENT ON COLUMN pipeline_run.cost_actual_json IS '实际成本';
COMMENT ON COLUMN pipeline_run.created_by IS '创建人用户 ID';
COMMENT ON COLUMN pipeline_run.retry_count IS '用户重试次数';
COMMENT ON COLUMN pipeline_run.max_retry IS '用户重试上限';
COMMENT ON COLUMN pipeline_run.lease_attempt IS '执行器租约接管次数';
COMMENT ON COLUMN pipeline_run.max_lease_attempts IS '执行器租约接管上限';
COMMENT ON COLUMN pipeline_run.cancel_requested IS '是否请求取消';
COMMENT ON COLUMN pipeline_run.priority IS '队列优先级';
COMMENT ON COLUMN pipeline_run.available_at IS '可领取时间';
COMMENT ON COLUMN pipeline_run.lease_owner IS '执行器租约持有者';
COMMENT ON COLUMN pipeline_run.lease_until IS '租约到期时间';
COMMENT ON COLUMN pipeline_run.heartbeat_at IS '执行器心跳时间';
COMMENT ON COLUMN pipeline_run.started_at IS '开始时间';
COMMENT ON COLUMN pipeline_run.finished_at IS '结束时间';
COMMENT ON COLUMN pipeline_run.error_code IS '错误码';
COMMENT ON COLUMN pipeline_run.error_message IS '错误信息';
COMMENT ON COLUMN pipeline_run.version IS '乐观锁版本';
COMMENT ON COLUMN pipeline_run.created_at IS '创建时间';
COMMENT ON COLUMN pipeline_run.updated_at IS '更新时间';

CREATE INDEX idx_pipeline_run_tenant_status_created
    ON pipeline_run (tenant_id, status, created_at DESC);
CREATE INDEX idx_pipeline_run_claim
    ON pipeline_run (status, available_at, priority DESC, created_at);
