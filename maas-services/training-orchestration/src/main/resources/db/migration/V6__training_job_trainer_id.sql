-- 训练配方选择（trainers.yaml 的 id）：显式指定，未指定时按 method 映射兜底
ALTER TABLE training_job ADD COLUMN IF NOT EXISTS trainer_id VARCHAR(64);
COMMENT ON COLUMN training_job.trainer_id IS '训练配方 ID（trainers.yaml），空则按 method 映射';
