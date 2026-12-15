-- =============================================================
-- V11__model_asset_variant_provenance.sql
-- 用途：基模收尾——变体血缘识别结果（provenance sidecar）
-- =============================================================

ALTER TABLE model_asset_variant ADD COLUMN IF NOT EXISTS provenance_json TEXT;
COMMENT ON COLUMN model_asset_variant.provenance_json IS '血缘识别（provenancekit）结果 JSON：family/decision/score/topK/status';
