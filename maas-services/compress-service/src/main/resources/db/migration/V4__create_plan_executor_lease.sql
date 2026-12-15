-- 方案执行器租约：多副本 compress-service 仅一个实例扫描 running plan。
CREATE TABLE IF NOT EXISTS plan_executor_lease (
  id BIGINT PRIMARY KEY,
  owner VARCHAR(64) NOT NULL,
  locked_until TIMESTAMPTZ,
  updated_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
COMMENT ON TABLE plan_executor_lease IS '压缩方案执行器租约（单扫描者）';
COMMENT ON COLUMN plan_executor_lease.id IS '固定为 1 的全局租约';
COMMENT ON COLUMN plan_executor_lease.owner IS '持有者实例 ID';
COMMENT ON COLUMN plan_executor_lease.locked_until IS '租约到期时间';
COMMENT ON COLUMN plan_executor_lease.updated_at IS '更新时间';

INSERT INTO plan_executor_lease (id, owner, locked_until)
VALUES (1, 'none', NULL)
ON CONFLICT (id) DO NOTHING;
