-- =============================================================
-- V9__model_asset_variant_ack.sql
-- 用途：基模收尾——变体合规人工确认（warn 需 ack 后方可调度）
-- =============================================================

ALTER TABLE model_asset_variant ADD COLUMN IF NOT EXISTS acked_at TIMESTAMPTZ;
ALTER TABLE model_asset_variant ADD COLUMN IF NOT EXISTS acked_by BIGINT;
ALTER TABLE model_asset_variant ADD COLUMN IF NOT EXISTS ack_note VARCHAR(255);

COMMENT ON COLUMN model_asset_variant.acked_at IS '合规人工确认时间（warn 放行 / 拒绝）';
COMMENT ON COLUMN model_asset_variant.acked_by IS '确认人用户 ID';
COMMENT ON COLUMN model_asset_variant.ack_note IS '确认备注（放行或拒绝理由）';

-- 变体级事件（如人工确认）无扫描任务，task_id 允许为空
ALTER TABLE model_asset_variant_event ALTER COLUMN task_id DROP NOT NULL;
