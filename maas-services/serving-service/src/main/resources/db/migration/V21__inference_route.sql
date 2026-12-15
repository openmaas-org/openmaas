-- 推理路由：stable/canary 端点 + 权重 + 会话 sticky。
CREATE TABLE inference_route (
    id                 BIGINT PRIMARY KEY,
    tenant_id          BIGINT       NOT NULL,
    name               VARCHAR(128) NOT NULL,
    stable_endpoint_id BIGINT       NOT NULL,
    canary_endpoint_id BIGINT       NOT NULL,
    canary_weight      INT          NOT NULL DEFAULT 0,
    sticky_key         VARCHAR(16)  NOT NULL DEFAULT 'session',
    status             VARCHAR(16)  NOT NULL DEFAULT 'draft',
    gate_policy_json   TEXT,
    created_by         VARCHAR(128),
    approved_by        VARCHAR(128),
    created_at         TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at         TIMESTAMPTZ  NOT NULL DEFAULT now()
);
CREATE INDEX idx_inference_route_tenant ON inference_route (tenant_id, created_at DESC);
COMMENT ON TABLE  inference_route IS '推理路由：stable/canary 端点与灰度权重';
COMMENT ON COLUMN inference_route.id IS '主键，雪花 ID';
COMMENT ON COLUMN inference_route.tenant_id IS '租户 ID';
COMMENT ON COLUMN inference_route.name IS '路由名';
COMMENT ON COLUMN inference_route.stable_endpoint_id IS '稳定版本推理端点 ID';
COMMENT ON COLUMN inference_route.canary_endpoint_id IS '灰度版本推理端点 ID';
COMMENT ON COLUMN inference_route.canary_weight IS '灰度流量百分比 0-100';
COMMENT ON COLUMN inference_route.sticky_key IS '粘性键：session/user/tenant';
COMMENT ON COLUMN inference_route.status IS '状态：draft/canary/production/rolled_back';
COMMENT ON COLUMN inference_route.gate_policy_json IS '门禁/回滚策略 JSON';
COMMENT ON COLUMN inference_route.created_by IS '创建人';
COMMENT ON COLUMN inference_route.approved_by IS '审批人';
COMMENT ON COLUMN inference_route.created_at IS '创建时间';
COMMENT ON COLUMN inference_route.updated_at IS '更新时间';
