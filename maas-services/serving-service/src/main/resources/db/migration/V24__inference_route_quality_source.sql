-- judge 抽样表增加来源：rule=业务规则，judge=LLM judge。
ALTER TABLE inference_route_quality_sample
    ADD COLUMN source VARCHAR(16) NOT NULL DEFAULT 'judge';
CREATE INDEX idx_inference_route_quality_source
    ON inference_route_quality_sample (tenant_id, route_id, source, created_at DESC);
COMMENT ON COLUMN inference_route_quality_sample.source IS '来源：rule=业务规则，judge=LLM judge';
