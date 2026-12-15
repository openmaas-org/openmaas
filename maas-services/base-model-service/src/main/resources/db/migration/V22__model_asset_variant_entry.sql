-- 变体级可下载入口：单文件权重路径与 sha256（平台优先 SDXL 单文件变体）
ALTER TABLE model_asset_variant ADD COLUMN IF NOT EXISTS entry_path VARCHAR(512);
ALTER TABLE model_asset_variant ADD COLUMN IF NOT EXISTS entry_digest VARCHAR(128);

COMMENT ON COLUMN model_asset_variant.entry_path IS '变体入口文件相对路径（如 sd_xl_base_1.0.safetensors）';
COMMENT ON COLUMN model_asset_variant.entry_digest IS '变体入口文件 sha256（hex）';
