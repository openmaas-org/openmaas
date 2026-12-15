-- =============================================================
-- V7__create_imagegen_task.sql
-- 用途：文生图异步任务（PostgreSQL 作为状态事实源与 SKIP LOCKED 队列）
-- 关联：ADR-0018 / ADR-0019
-- =============================================================

CREATE TABLE imagegen_task (
  id                   BIGINT PRIMARY KEY,
  tenant_id            BIGINT       NOT NULL,
  idempotency_key      VARCHAR(128) NOT NULL,
  status               VARCHAR(16)  NOT NULL DEFAULT 'queued',
  priority             INT          NOT NULL DEFAULT 0,
  model_id             VARCHAR(128) NOT NULL,
  base_digest          VARCHAR(128) NOT NULL,
  adapter_digest       VARCHAR(128),
  prompt               TEXT         NOT NULL,
  negative_prompt      TEXT,
  width                INT          NOT NULL DEFAULT 1024,
  height               INT          NOT NULL DEFAULT 1024,
  steps                INT          NOT NULL DEFAULT 30,
  cfg                  DOUBLE PRECISION NOT NULL DEFAULT 7.0,
  seed                 BIGINT,
  scheduler            VARCHAR(32)  NOT NULL DEFAULT 'DPM++ 2M',
  attempts             INT          NOT NULL DEFAULT 0,
  max_attempts         INT          NOT NULL DEFAULT 2,
  lease_until          TIMESTAMPTZ,
  worker_id            VARCHAR(64),
  error_code           VARCHAR(64),
  error_message        TEXT,
  output_bucket        VARCHAR(128),
  output_key           VARCHAR(512),
  cancel_requested_at  TIMESTAMPTZ,
  created_at           TIMESTAMPTZ  NOT NULL DEFAULT now(),
  started_at           TIMESTAMPTZ,
  finished_at          TIMESTAMPTZ,
  updated_at           TIMESTAMPTZ  NOT NULL DEFAULT now()
);

COMMENT ON TABLE imagegen_task IS '文生图异步任务；PostgreSQL 为唯一状态事实源，SKIP LOCKED 出队';
COMMENT ON COLUMN imagegen_task.id IS '主键，雪花 ID';
COMMENT ON COLUMN imagegen_task.tenant_id IS '租户 ID';
COMMENT ON COLUMN imagegen_task.idempotency_key IS '幂等键；租户内唯一';
COMMENT ON COLUMN imagegen_task.status IS '状态：queued/leased/loading/running/postprocessing/succeeded/failed/cancelled';
COMMENT ON COLUMN imagegen_task.priority IS '优先级，数值越大越优先';
COMMENT ON COLUMN imagegen_task.model_id IS '模型标识（SDXL 等）';
COMMENT ON COLUMN imagegen_task.base_digest IS '基模不可变 digest';
COMMENT ON COLUMN imagegen_task.adapter_digest IS 'LoRA/适配器 digest，可空';
COMMENT ON COLUMN imagegen_task.prompt IS '正向提示词（不写入公开日志）';
COMMENT ON COLUMN imagegen_task.negative_prompt IS '负向提示词，可空';
COMMENT ON COLUMN imagegen_task.width IS '输出宽度';
COMMENT ON COLUMN imagegen_task.height IS '输出高度';
COMMENT ON COLUMN imagegen_task.steps IS '推理步数';
COMMENT ON COLUMN imagegen_task.cfg IS 'CFG scale';
COMMENT ON COLUMN imagegen_task.seed IS '随机种子，可空';
COMMENT ON COLUMN imagegen_task.scheduler IS '采样器';
COMMENT ON COLUMN imagegen_task.attempts IS '已尝试次数';
COMMENT ON COLUMN imagegen_task.max_attempts IS '最大尝试次数';
COMMENT ON COLUMN imagegen_task.lease_until IS '租约到期时间';
COMMENT ON COLUMN imagegen_task.worker_id IS '持租约的 worker';
COMMENT ON COLUMN imagegen_task.error_code IS '失败错误码';
COMMENT ON COLUMN imagegen_task.error_message IS '失败原因（脱敏）';
COMMENT ON COLUMN imagegen_task.output_bucket IS '输出对象桶';
COMMENT ON COLUMN imagegen_task.output_key IS '输出对象 key';
COMMENT ON COLUMN imagegen_task.cancel_requested_at IS '取消请求时间；非空表示取消意图';
COMMENT ON COLUMN imagegen_task.created_at IS '创建时间';
COMMENT ON COLUMN imagegen_task.started_at IS '首次租约/开始时间';
COMMENT ON COLUMN imagegen_task.finished_at IS '终态时间';
COMMENT ON COLUMN imagegen_task.updated_at IS '更新时间';

CREATE UNIQUE INDEX uk_imagegen_task_idempotency
  ON imagegen_task (tenant_id, idempotency_key);
COMMENT ON INDEX uk_imagegen_task_idempotency IS '同租户幂等键唯一';

CREATE INDEX idx_imagegen_task_queue
  ON imagegen_task (status, priority DESC, created_at ASC);
COMMENT ON INDEX idx_imagegen_task_queue IS 'queued 队列出队';

CREATE INDEX idx_imagegen_task_tenant_status
  ON imagegen_task (tenant_id, status, created_at DESC);
COMMENT ON INDEX idx_imagegen_task_tenant_status IS '租户任务列表/统计';

CREATE INDEX idx_imagegen_task_lease
  ON imagegen_task (lease_until)
  WHERE lease_until IS NOT NULL;
COMMENT ON INDEX idx_imagegen_task_lease IS '租约超时扫描';

CREATE INDEX idx_imagegen_task_worker
  ON imagegen_task (worker_id, status);
COMMENT ON INDEX idx_imagegen_task_worker IS 'worker 对账';
