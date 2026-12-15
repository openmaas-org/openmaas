-- 组件状态变更历史（详情页时间线）
CREATE TABLE IF NOT EXISTS node_component_event (
    id           BIGINT PRIMARY KEY,
    tenant_id    BIGINT NOT NULL DEFAULT 0,
    component_id VARCHAR(64) NOT NULL,
    type         VARCHAR(32) NOT NULL,
    detail       VARCHAR(512),
    actor        VARCHAR(64),
    created_at   TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX IF NOT EXISTS idx_node_component_event ON node_component_event (component_id, id);
COMMENT ON TABLE node_component_event IS '组件状态/操作历史';
