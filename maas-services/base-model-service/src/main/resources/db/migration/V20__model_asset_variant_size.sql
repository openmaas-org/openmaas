-- =============================================================
-- V20__model_asset_variant_size.sql
-- 用途：变体文件总大小落库（扫描时汇总 files[].size），供列表聚合/按大小滑尺过滤。
-- =============================================================

ALTER TABLE model_asset_variant ADD COLUMN IF NOT EXISTS size_bytes BIGINT;
COMMENT ON COLUMN model_asset_variant.size_bytes IS '变体文件总大小（字节，扫描时汇总 files[].size）';
