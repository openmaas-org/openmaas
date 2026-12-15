-- =============================================================
-- V2__extend_inference_endpoint.sql
-- 用途：扩展 inference_instance 以支持「基模 + LoRA」推理端点
-- 说明：复用既有 inference_instance 表；engine 即 backend（新增 transformers）
-- =============================================================

-- 允许仅基模端点（artifact_id 可空）
ALTER TABLE inference_instance ALTER COLUMN artifact_id DROP NOT NULL;
COMMENT ON COLUMN inference_instance.artifact_id IS '逻辑引用 model_artifact.id（跨服务，无 FK）；可空=仅基模，非空=基模+LoRA';

-- LoRA 推理端点字段
ALTER TABLE inference_instance ADD COLUMN precision     VARCHAR(16);
ALTER TABLE inference_instance ADD COLUMN device        VARCHAR(16);
ALTER TABLE inference_instance ADD COLUMN max_loras     INT          NOT NULL DEFAULT 1;
ALTER TABLE inference_instance ADD COLUMN max_lora_rank INT          NOT NULL DEFAULT 16;
ALTER TABLE inference_instance ADD COLUMN lora_name     VARCHAR(128);

COMMENT ON COLUMN inference_instance.precision     IS '推理精度: bf16/fp16/fp32，可空（按后端默认）';
COMMENT ON COLUMN inference_instance.device        IS '设备: auto/rocm/cuda/cpu/dry-run，可空（默认 auto）';
COMMENT ON COLUMN inference_instance.max_loras     IS 'vLLM 最大并发 LoRA 数，默认 1';
COMMENT ON COLUMN inference_instance.max_lora_rank IS 'vLLM 最大 LoRA rank（需 >= adapter r），默认 16';
COMMENT ON COLUMN inference_instance.lora_name     IS '平台内 LoRA 名称（请求 model 字段使用），可空';
