-- =============================================================
-- V10__compression_plan_archive.sql
-- 用途：压缩方案归档（仅影响列表可见性，不改变执行状态）。
-- =============================================================

ALTER TABLE compression_plan ADD COLUMN IF NOT EXISTS archived_at TIMESTAMPTZ;
ALTER TABLE compression_plan ADD COLUMN IF NOT EXISTS archived_by BIGINT;

COMMENT ON COLUMN compression_plan.archived_at IS '归档时间；非空表示不在默认列表展示';
COMMENT ON COLUMN compression_plan.archived_by IS '归档人用户 ID';

CREATE INDEX idx_plan_archive
  ON compression_plan (tenant_id, archived_at, created_at DESC);
COMMENT ON INDEX idx_plan_archive IS '按租户/归档状态/创建时间筛选';
