-- =============================================================
-- V2__create_gpu_policy.sql
-- 用途：GPU 调度策略（M2）——空闲卸载阈值与唤醒策略
-- 约束：单库 maas，schema=gpu；按 scope(global|runtime|endpoint) 覆盖
-- =============================================================

CREATE TABLE gpu_policy (
  id                       BIGINT       PRIMARY KEY,
  tenant_id                BIGINT       NOT NULL DEFAULT 0,
  scope                    VARCHAR(16)  NOT NULL,
  scope_key                VARCHAR(128) NOT NULL DEFAULT '',
  idle_ttl_seconds         INT          NOT NULL DEFAULT 0,
  wake_on_request          BOOLEAN      NOT NULL DEFAULT false,
  max_concurrent_wakeups   INT          NOT NULL DEFAULT 2,
  unfree_training          BOOLEAN      NOT NULL DEFAULT false,
  created_at               TIMESTAMPTZ  NOT NULL DEFAULT now(),
  updated_at               TIMESTAMPTZ  NOT NULL DEFAULT now(),
  version                  INT          NOT NULL DEFAULT 0
);

COMMENT ON TABLE  gpu_policy                         IS 'GPU 调度策略表；按 scope 覆盖（global/runtime/endpoint）';
COMMENT ON COLUMN gpu_policy.id                      IS '主键，雪花 ID';
COMMENT ON COLUMN gpu_policy.tenant_id               IS '租户 ID，默认 0';
COMMENT ON COLUMN gpu_policy.scope                   IS '生效范围: global/runtime/endpoint';
COMMENT ON COLUMN gpu_policy.scope_key               IS '范围键: global 为空串；runtime 为运行时类型；endpoint 为端点 ID';
COMMENT ON COLUMN gpu_policy.idle_ttl_seconds        IS '推理空闲卸载阈值（秒），0=禁用';
COMMENT ON COLUMN gpu_policy.wake_on_request         IS '是否允许请求到达自动唤醒（默认 false，手动唤醒）';
COMMENT ON COLUMN gpu_policy.max_concurrent_wakeups  IS '最大并发冷启动数（默认 2）';
COMMENT ON COLUMN gpu_policy.unfree_training         IS '是否允许释放/暂停训练任务（默认 false）';
COMMENT ON COLUMN gpu_policy.created_at              IS '创建时间，默认 now()';
COMMENT ON COLUMN gpu_policy.updated_at              IS '更新时间';
COMMENT ON COLUMN gpu_policy.version                 IS '乐观锁版本号，默认 0';

CREATE UNIQUE INDEX uk_gpu_policy ON gpu_policy (tenant_id, scope, scope_key);
COMMENT ON INDEX uk_gpu_policy IS '同租户同范围唯一';
CREATE INDEX idx_gpu_policy_scope ON gpu_policy (tenant_id, scope);
COMMENT ON INDEX idx_gpu_policy_scope IS '按范围类型筛选';
