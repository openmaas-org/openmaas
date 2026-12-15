-- GPU QoS demand 扩展：作用域、优先级、deadline 与原因。
-- demand 仍是软信号，不替代 gpu_lease；BATCH 只用于可见性/准入，不触发 yield。
ALTER TABLE gpu_qos_demand
  ADD COLUMN node_id      VARCHAR(128),
  ADD COLUMN device_index INTEGER,
  ADD COLUMN pool         VARCHAR(64),
  ADD COLUMN priority     INTEGER NOT NULL DEFAULT 50,
  ADD COLUMN deadline_at  TIMESTAMPTZ,
  ADD COLUMN reason       VARCHAR(64);

CREATE INDEX idx_gpu_qos_scope
  ON gpu_qos_demand (tenant_id, qos_class, node_id, device_index, pool, expires_at);

COMMENT ON COLUMN gpu_qos_demand.node_id IS '目标节点；空=租户/全局作用域';
COMMENT ON COLUMN gpu_qos_demand.device_index IS '目标 GPU 序号；空=节点/全局作用域';
COMMENT ON COLUMN gpu_qos_demand.pool IS 'GPU 资源池/设备组；空=不按池过滤';
COMMENT ON COLUMN gpu_qos_demand.priority IS '交互优先级 0-100；越大越优先';
COMMENT ON COLUMN gpu_qos_demand.deadline_at IS '业务期望完成时间；心跳不延长该时间';
COMMENT ON COLUMN gpu_qos_demand.reason IS '需求原因，如 user-request/batch-admission';
