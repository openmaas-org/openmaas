-- =============================================================
-- V17__dataset_tags.sql
-- 用途：数据集版本标签（导入元数据补全/后续编辑）
-- =============================================================

ALTER TABLE dataset ADD COLUMN tags_json TEXT;
COMMENT ON COLUMN dataset.tags_json IS '标签 JSON 字符串数组，如 ["finance","sft"]';
