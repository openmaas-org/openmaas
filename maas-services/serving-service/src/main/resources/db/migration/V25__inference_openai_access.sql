-- =============================================================
-- V25__inference_openai_access.sql
-- 用途：OpenAI 兼容入口的租户级推理 API Key 与逻辑模型别名映射
-- 说明：Key 仅负责认证租户与可见模型范围；别名负责选择端点/路由
-- =============================================================

CREATE TABLE inference_api_key (
    id                  BIGINT PRIMARY KEY,
    tenant_id           BIGINT       NOT NULL,
    name                VARCHAR(128) NOT NULL,
    key_hash            VARCHAR(128) NOT NULL,
    key_prefix          VARCHAR(32)  NOT NULL,
    allowed_models_json TEXT,
    expires_at          TIMESTAMPTZ,
    revoked_at          TIMESTAMPTZ,
    created_by          VARCHAR(128),
    created_at          TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at          TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT uk_inference_api_key_hash UNIQUE (key_hash)
);
CREATE INDEX idx_inference_api_key_tenant ON inference_api_key (tenant_id, created_at DESC);
COMMENT ON TABLE  inference_api_key IS '租户级推理 API Key；仅存哈希，用于 OpenAI 兼容入口认证';
COMMENT ON COLUMN inference_api_key.id IS '主键，雪花 ID';
COMMENT ON COLUMN inference_api_key.tenant_id IS '所属租户 ID';
COMMENT ON COLUMN inference_api_key.name IS 'Key 名称/用途说明';
COMMENT ON COLUMN inference_api_key.key_hash IS 'API Key 的 SHA-256 hex；明文不落库';
COMMENT ON COLUMN inference_api_key.key_prefix IS 'Key 展示前缀';
COMMENT ON COLUMN inference_api_key.allowed_models_json IS '允许访问的逻辑模型别名 JSON 数组；空=全部可见别名';
COMMENT ON COLUMN inference_api_key.expires_at IS '过期时间；空=不过期';
COMMENT ON COLUMN inference_api_key.revoked_at IS '撤销时间；非空=已撤销';
COMMENT ON COLUMN inference_api_key.created_by IS '创建人';
COMMENT ON COLUMN inference_api_key.created_at IS '创建时间';
COMMENT ON COLUMN inference_api_key.updated_at IS '更新时间';

CREATE TABLE inference_model_alias (
    id          BIGINT PRIMARY KEY,
    tenant_id   BIGINT       NOT NULL,
    alias       VARCHAR(128) NOT NULL,
    target_type VARCHAR(16)  NOT NULL,
    target_id   BIGINT       NOT NULL,
    description VARCHAR(512),
    enabled     BOOLEAN      NOT NULL DEFAULT true,
    created_by  VARCHAR(128),
    created_at  TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at  TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT uk_inference_model_alias UNIQUE (tenant_id, alias),
    CONSTRAINT ck_inference_model_alias_target CHECK (target_type IN ('endpoint', 'route'))
);
CREATE INDEX idx_inference_model_alias_target
    ON inference_model_alias (tenant_id, target_type, target_id);
COMMENT ON TABLE  inference_model_alias IS 'OpenAI 逻辑模型别名到推理端点/路由的映射';
COMMENT ON COLUMN inference_model_alias.id IS '主键，雪花 ID';
COMMENT ON COLUMN inference_model_alias.tenant_id IS '所属租户 ID';
COMMENT ON COLUMN inference_model_alias.alias IS '对外 model 字段使用的稳定别名（租户内唯一）';
COMMENT ON COLUMN inference_model_alias.target_type IS '目标类型：endpoint/route';
COMMENT ON COLUMN inference_model_alias.target_id IS '目标推理端点 ID 或推理路由 ID';
COMMENT ON COLUMN inference_model_alias.description IS '别名说明';
COMMENT ON COLUMN inference_model_alias.enabled IS '是否启用';
COMMENT ON COLUMN inference_model_alias.created_by IS '创建人';
COMMENT ON COLUMN inference_model_alias.created_at IS '创建时间';
COMMENT ON COLUMN inference_model_alias.updated_at IS '更新时间';
