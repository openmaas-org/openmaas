-- =============================================================
-- V4__inference_endpoint_version.sql
-- 用途：记录推理端点的版本切换历史（创建/回滚/LoRA 加载与卸载）
-- =============================================================

CREATE TABLE inference_endpoint_version (
    id             BIGINT PRIMARY KEY,
    tenant_id      BIGINT       NOT NULL,
    endpoint_id    BIGINT       NOT NULL,
    artifact_id    BIGINT,
    base_model_id  BIGINT,
    engine         VARCHAR(32),
    lora_name      VARCHAR(128),
    action         VARCHAR(32)  NOT NULL,
    operator       VARCHAR(128),
    created_at     TIMESTAMPTZ  NOT NULL DEFAULT now()
);

CREATE INDEX idx_inference_endpoint_version_endpoint
    ON inference_endpoint_version (endpoint_id, created_at DESC);

COMMENT ON TABLE inference_endpoint_version IS '推理端点版本切换历史';
COMMENT ON COLUMN inference_endpoint_version.tenant_id IS '租户 ID';
COMMENT ON COLUMN inference_endpoint_version.endpoint_id IS '推理端点 ID';
COMMENT ON COLUMN inference_endpoint_version.artifact_id IS '版本对应的制品 ID；可空=仅基模';
COMMENT ON COLUMN inference_endpoint_version.base_model_id IS '基模 ID';
COMMENT ON COLUMN inference_endpoint_version.engine IS '推理引擎';
COMMENT ON COLUMN inference_endpoint_version.lora_name IS 'LoRA 名称；可空';
COMMENT ON COLUMN inference_endpoint_version.action IS '动作：create/rollback/load_lora/unload_lora';
COMMENT ON COLUMN inference_endpoint_version.operator IS '操作人';
COMMENT ON COLUMN inference_endpoint_version.created_at IS '创建时间';
