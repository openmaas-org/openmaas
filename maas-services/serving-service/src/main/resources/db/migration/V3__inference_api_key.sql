-- =============================================================
-- V3__inference_api_key.sql
-- 用途：推理端点 API Key 只存 hash；明文仅创建/轮换返回一次
-- =============================================================

ALTER TABLE inference_instance ADD COLUMN api_key_hash      VARCHAR(128);
ALTER TABLE inference_instance ADD COLUMN api_key_prefix    VARCHAR(32);
ALTER TABLE inference_instance ADD COLUMN api_key_created_at TIMESTAMPTZ;
ALTER TABLE inference_instance ADD COLUMN api_key_revoked_at TIMESTAMPTZ;

COMMENT ON COLUMN inference_instance.api_key_hash       IS '端点 API Key 的 SHA-256 hex；明文不落库';
COMMENT ON COLUMN inference_instance.api_key_prefix     IS 'Key 前缀，用于展示/排障';
COMMENT ON COLUMN inference_instance.api_key_created_at IS 'Key 创建时间';
COMMENT ON COLUMN inference_instance.api_key_revoked_at IS 'Key 撤销时间；非空=已撤销';
