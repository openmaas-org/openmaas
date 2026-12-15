-- 推理路由事件：权重变更、审批、自动回滚与指标快照。
CREATE TABLE inference_route_event (
    id           BIGINT PRIMARY KEY,
    tenant_id    BIGINT       NOT NULL,
    route_id     BIGINT       NOT NULL,
    event_type   VARCHAR(32)  NOT NULL,
    from_weight  INT,
    to_weight    INT,
    from_status  VARCHAR(16),
    to_status    VARCHAR(16),
    reason       VARCHAR(512),
    metrics_json TEXT,
    operator     VARCHAR(128),
    created_at   TIMESTAMPTZ  NOT NULL DEFAULT now()
);
CREATE INDEX idx_inference_route_event_route
    ON inference_route_event (tenant_id, route_id, created_at DESC);
COMMENT ON TABLE  inference_route_event IS '推理路由事件：权重变更、审批、自动回滚';
COMMENT ON COLUMN inference_route_event.id IS '主键，雪花 ID';
COMMENT ON COLUMN inference_route_event.tenant_id IS '租户 ID';
COMMENT ON COLUMN inference_route_event.route_id IS '推理路由 ID';
COMMENT ON COLUMN inference_route_event.event_type IS '事件类型：created/weight_changed/auto_rollback/manual_rollback';
COMMENT ON COLUMN inference_route_event.from_weight IS '变更前权重';
COMMENT ON COLUMN inference_route_event.to_weight IS '变更后权重';
COMMENT ON COLUMN inference_route_event.from_status IS '变更前状态';
COMMENT ON COLUMN inference_route_event.to_status IS '变更后状态';
COMMENT ON COLUMN inference_route_event.reason IS '事件原因';
COMMENT ON COLUMN inference_route_event.metrics_json IS '触发时指标快照 JSON';
COMMENT ON COLUMN inference_route_event.operator IS '操作人；自动回滚为 auto-rollback';
COMMENT ON COLUMN inference_route_event.created_at IS '创建时间';
