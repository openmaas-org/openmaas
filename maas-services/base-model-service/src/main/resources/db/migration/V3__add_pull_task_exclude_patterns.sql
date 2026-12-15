-- =============================================================
-- V3__add_pull_task_exclude_patterns.sql
-- 用途：拉取任务支持 exclude 通配（include 已存于 files_json）
-- 说明：source 取值 hf/modelscope（老数据 source 均为 hf，无需回填）
-- =============================================================

ALTER TABLE model_pull_task ADD COLUMN exclude_patterns JSONB;

COMMENT ON COLUMN model_pull_task.exclude_patterns IS '排除文件通配 JSON 数组，如 ["*.bin","*.h5"]；为空表示不排除';
