-- 图像生成任务平台资产 ID（基模/变体/适配器），用于审计与后续 serving 解析
ALTER TABLE imagegen_task ADD COLUMN IF NOT EXISTS base_model_id BIGINT;
ALTER TABLE imagegen_task ADD COLUMN IF NOT EXISTS variant_id BIGINT;
ALTER TABLE imagegen_task ADD COLUMN IF NOT EXISTS adapter_artifact_id BIGINT;

COMMENT ON COLUMN imagegen_task.base_model_id IS '基模 ID（base-model-service）';
COMMENT ON COLUMN imagegen_task.variant_id IS '基模变体 ID（base-model-service）';
COMMENT ON COLUMN imagegen_task.adapter_artifact_id IS 'LoRA 制品 ID（artifact-service）';
