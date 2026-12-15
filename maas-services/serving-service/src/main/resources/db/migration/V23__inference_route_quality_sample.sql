-- 推理路由 judge 抽样结果：仅存判定与摘要，不落原始 prompt/response。
CREATE TABLE inference_route_quality_sample (
    id           BIGINT PRIMARY KEY,
    tenant_id    BIGINT       NOT NULL,
    route_id     BIGINT       NOT NULL,
    endpoint_id  BIGINT       NOT NULL,
    branch       VARCHAR(16)  NOT NULL,
    session_id   VARCHAR(128),
    passed       BOOLEAN      NOT NULL,
    score        DOUBLE PRECISION,
    reason       VARCHAR(512),
    judge_model  VARCHAR(128),
    latency_ms   BIGINT,
    created_at   TIMESTAMPTZ  NOT NULL DEFAULT now()
);
CREATE INDEX idx_inference_route_quality_route
    ON inference_route_quality_sample (tenant_id, route_id, created_at DESC);
COMMENT ON TABLE  inference_route_quality_sample IS '推理路由 judge 抽样结果';
COMMENT ON COLUMN inference_route_quality_sample.id IS '主键，雪花 ID';
COMMENT ON COLUMN inference_route_quality_sample.tenant_id IS '租户 ID';
COMMENT ON COLUMN inference_route_quality_sample.route_id IS '推理路由 ID';
COMMENT ON COLUMN inference_route_quality_sample.endpoint_id IS '命中的推理端点 ID';
COMMENT ON COLUMN inference_route_quality_sample.branch IS '分支：stable/canary';
COMMENT ON COLUMN inference_route_quality_sample.session_id IS '会话 ID';
COMMENT ON COLUMN inference_route_quality_sample.passed IS 'judge 是否通过';
COMMENT ON COLUMN inference_route_quality_sample.score IS 'judge 分数 0-1';
COMMENT ON COLUMN inference_route_quality_sample.reason IS 'judge 理由摘要';
COMMENT ON COLUMN inference_route_quality_sample.judge_model IS 'judge 模型名';
COMMENT ON COLUMN inference_route_quality_sample.latency_ms IS 'judge 调用耗时毫秒';
COMMENT ON COLUMN inference_route_quality_sample.created_at IS '创建时间';
