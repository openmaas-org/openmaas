-- 训练创建向导契约扩展（ADR-0014 / P1）：新增可选字段，向后兼容（仅加列，NULL 默认）
ALTER TABLE training_job ADD COLUMN IF NOT EXISTS description text;
ALTER TABLE training_job ADD COLUMN IF NOT EXISTS tags_json text;
ALTER TABLE training_job ADD COLUMN IF NOT EXISTS base_model_variant varchar(128);
ALTER TABLE training_job ADD COLUMN IF NOT EXISTS validation_dataset_id bigint;
ALTER TABLE training_job ADD COLUMN IF NOT EXISTS test_dataset_id bigint;
ALTER TABLE training_job ADD COLUMN IF NOT EXISTS output_name varchar(128);
ALTER TABLE training_job ADD COLUMN IF NOT EXISTS output_path varchar(256);

COMMENT ON COLUMN training_job.description IS '任务描述（向导基本信息）';
COMMENT ON COLUMN training_job.tags_json IS '任务标签数组 JSON（如 ["金融","客服"]）';
COMMENT ON COLUMN training_job.base_model_variant IS '基座模型变体 key（空=默认/自动选可调度变体）';
COMMENT ON COLUMN training_job.validation_dataset_id IS '验证集数据集 ID（可空）';
COMMENT ON COLUMN training_job.test_dataset_id IS '测试集数据集 ID（可空）';
COMMENT ON COLUMN training_job.output_name IS '输出产物名（空=服务端默认 {base}-finetune-{yyyyMMdd}）';
COMMENT ON COLUMN training_job.output_path IS '输出尾部子路径（前缀系统固定，相对路径，禁 .. 与绝对路径）';
