-- =============================================================
-- V13__model_pull_task_reused_bytes.sql
-- 用途：拉取任务“已拉取量”口径——已存在/续传（复用）字节数
-- =============================================================
ALTER TABLE model_pull_task ADD COLUMN IF NOT EXISTS reused_bytes BIGINT DEFAULT 0;
COMMENT ON COLUMN model_pull_task.reused_bytes IS '复用字节（已存在文件/断点续传），计入已拉取量但不计入速率';
