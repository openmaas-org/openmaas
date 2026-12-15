-- =============================================================
-- V14__training_job_subsets.sql
-- 用途：训练任务可选择数据集子集（train/val/test）；引用 dataset_subset.id，可空。
-- 兼容：仅加列，NULL 默认（不传子集=整份数据集，行为不变）。
-- =============================================================

ALTER TABLE training_job ADD COLUMN IF NOT EXISTS train_subset_id bigint;
ALTER TABLE training_job ADD COLUMN IF NOT EXISTS validation_subset_id bigint;
ALTER TABLE training_job ADD COLUMN IF NOT EXISTS test_subset_id bigint;

COMMENT ON COLUMN training_job.train_subset_id      IS '训练集子集 ID（dataset_subset.id，可空=整份数据集）';
COMMENT ON COLUMN training_job.validation_subset_id IS '验证集子集 ID（dataset_subset.id，可空）';
COMMENT ON COLUMN training_job.test_subset_id       IS '测试集子集 ID（dataset_subset.id，可空）';
