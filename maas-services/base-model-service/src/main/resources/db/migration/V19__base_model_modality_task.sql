-- =============================================================
-- V19__base_model_modality_task.sql
-- 用途：为基模增加结构化“模态/任务类型”，供向导按“能干什么”筛选（NLP/CV/多模态等）。
-- 来源：拉取时由 HF pipeline_tag/library_name/tags 采集；扫描时由 config.json 兜底；注册可显式传入。
-- =============================================================

ALTER TABLE base_model ADD COLUMN IF NOT EXISTS modality  VARCHAR(16);
ALTER TABLE base_model ADD COLUMN IF NOT EXISTS task_type VARCHAR(48);

COMMENT ON COLUMN base_model.modality  IS '模态: text/image/audio/video/multimodal，可空';
COMMENT ON COLUMN base_model.task_type IS '任务类型（HF pipeline_tag）: text-generation/image-classification/automatic-speech-recognition 等，可空';

CREATE INDEX IF NOT EXISTS idx_base_model_modality ON base_model (tenant_id, modality);
COMMENT ON INDEX idx_base_model_modality IS '按模态筛选';
CREATE INDEX IF NOT EXISTS idx_base_model_task_type ON base_model (tenant_id, task_type);
COMMENT ON INDEX idx_base_model_task_type IS '按任务类型筛选';
