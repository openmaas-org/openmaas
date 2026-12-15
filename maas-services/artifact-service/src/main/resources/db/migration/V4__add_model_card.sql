-- =============================================================
-- V4__add_model_card.sql
-- 用途：制品 Model Card（M1 发布门禁）；PROD 前必须完整。
-- =============================================================
ALTER TABLE model_artifact ADD COLUMN IF NOT EXISTS model_card_json JSONB;
COMMENT ON COLUMN model_artifact.model_card_json IS 'Model Card v1（用途/范围/训练数据/限制/许可）';
