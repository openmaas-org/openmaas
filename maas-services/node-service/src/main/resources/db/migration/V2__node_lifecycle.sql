-- 节点全生命周期：状态扩展（decommissioning/decommissioned）与事件审计
COMMENT ON COLUMN node.status IS '状态：online/offline/disabled/decommissioning/decommissioned';
COMMENT ON COLUMN node_component.status IS '状态：pending/deploying/running/stopping/stopped/failed/upgrading/uninstalling/unknown/removed';

CREATE TABLE node_event (
  id         BIGINT       PRIMARY KEY,
  tenant_id  BIGINT       NOT NULL DEFAULT 0,
  node_id    VARCHAR(32)  NOT NULL,
  type       VARCHAR(32)  NOT NULL,
  detail     VARCHAR(512),
  actor      VARCHAR(64),
  created_at TIMESTAMPTZ  NOT NULL DEFAULT now()
);
COMMENT ON TABLE  node_event            IS '节点生命周期事件（enable/disable/decommission/purge 等）';
COMMENT ON COLUMN node_event.id         IS '主键，雪花 ID';
COMMENT ON COLUMN node_event.tenant_id  IS '租户 ID';
COMMENT ON COLUMN node_event.node_id    IS '节点业务标识';
COMMENT ON COLUMN node_event.type       IS '事件类型';
COMMENT ON COLUMN node_event.detail     IS '事件详情';
COMMENT ON COLUMN node_event.actor      IS '操作者';
COMMENT ON COLUMN node_event.created_at IS '创建时间';
CREATE INDEX idx_node_event_node ON node_event (node_id, created_at);
COMMENT ON INDEX idx_node_event_node IS '按节点按时间查询事件';
