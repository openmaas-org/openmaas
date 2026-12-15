-- =============================================================
-- V20__training_version_splits.sql
-- 用途：训练任务可按已发布训练版本的 manifest split 读取数据
-- 说明：datasetId 继续作为训练版本 ID；旧 subset 字段保留兼容
-- =============================================================

ALTER TABLE training_job ADD COLUMN train_split VARCHAR(16);
ALTER TABLE training_job ADD COLUMN validation_split VARCHAR(16);
ALTER TABLE training_job ADD COLUMN test_split VARCHAR(16);

COMMENT ON COLUMN training_job.train_split IS '训练 split，非空时使用 manifest 解析';
COMMENT ON COLUMN training_job.validation_split IS '验证 split，可空';
COMMENT ON COLUMN training_job.test_split IS '测试 split，可空';
