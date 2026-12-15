-- =============================================================
-- V10__model_asset_event_idempotency.sql
-- 用途：基模资产事件幂等（eventId 唯一，重复回填忽略）
-- =============================================================

CREATE UNIQUE INDEX IF NOT EXISTS uq_model_asset_event_event_id
  ON model_asset_variant_event (event_id)
  WHERE event_id IS NOT NULL;

COMMENT ON INDEX uq_model_asset_event_event_id IS '事件幂等键唯一索引（见规划 §2.5）';
