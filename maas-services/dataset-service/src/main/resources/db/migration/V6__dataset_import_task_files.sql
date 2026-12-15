-- =============================================================
-- V6__dataset_import_task_files.sql
-- 用途：持久化导入文件通配符，暂停/恢复、重派、自动重试时复用过滤条件
-- =============================================================

ALTER TABLE dataset_import_task ADD COLUMN files_json TEXT;
COMMENT ON COLUMN dataset_import_task.files_json IS '导入文件通配符（换行分隔），空=全量；用于恢复/重派';
