-- =============================================================
-- V18__model_asset_variant_role.sql
-- 用途：变体角色（最小可部署单位定义）——model=可独立部署；component=管线子组件（默认不可单独调度）。
-- =============================================================
ALTER TABLE model_asset_variant ADD COLUMN IF NOT EXISTS role VARCHAR(16) NOT NULL DEFAULT 'model';
COMMENT ON COLUMN model_asset_variant.role IS '变体角色：model=可独立部署；component=管线子组件（默认不可单独调度）';
