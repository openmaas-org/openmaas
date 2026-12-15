-- =============================================================
-- V5__inference_auth_mode.sql
-- 用途：端点临时免密调试模式（TTL 到期自动恢复鉴权）
-- =============================================================

ALTER TABLE inference_instance ADD COLUMN auth_mode VARCHAR(16) NOT NULL DEFAULT 'api_key';
ALTER TABLE inference_instance ADD COLUMN auth_disabled_until TIMESTAMPTZ;

COMMENT ON COLUMN inference_instance.auth_mode IS '鉴权模式：api_key/none；none 仅在 auth_disabled_until 前生效';
COMMENT ON COLUMN inference_instance.auth_disabled_until IS '临时免密到期时间；到期后自动恢复 API Key 鉴权';
