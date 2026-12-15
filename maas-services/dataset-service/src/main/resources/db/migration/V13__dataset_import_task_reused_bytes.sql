-- =============================================================
-- V13__dataset_import_task_reused_bytes.sql
-- 用途：导入进度对齐基模拉取——记录「复用字节」（续传/已存在，计入已下载但不计入速率）。
-- =============================================================
ALTER TABLE dataset_import_task ADD COLUMN IF NOT EXISTS reused_bytes BIGINT NOT NULL DEFAULT 0;
COMMENT ON COLUMN dataset_import_task.reused_bytes IS '复用字节（断点续传/已存在文件，计入已下载量但不计入速率）';
