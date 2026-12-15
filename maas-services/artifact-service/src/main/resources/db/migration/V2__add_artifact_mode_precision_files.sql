-- =============================================================
-- V2__add_artifact_mode_precision_files.sql
-- 用途：制品记录运行模式/精度与产物文件清单（Phase 3）
-- =============================================================

ALTER TABLE model_artifact ADD COLUMN mode       VARCHAR(16);
ALTER TABLE model_artifact ADD COLUMN precision  VARCHAR(16);
ALTER TABLE model_artifact ADD COLUMN files_json JSONB;

COMMENT ON COLUMN model_artifact.mode       IS '产物生成时的运行模式: dry-run/cpu/rocm-gpu/cuda-gpu';
COMMENT ON COLUMN model_artifact.precision  IS '产物生成时的精度: bf16/fp16/fp32';
COMMENT ON COLUMN model_artifact.files_json IS '产物文件清单 JSON 数组，如 ["adapter_model.safetensors","adapter_config.json"]';
