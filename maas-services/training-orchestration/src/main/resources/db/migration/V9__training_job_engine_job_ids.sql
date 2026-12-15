-- 多机作业：engine_job_id 存多节点（逗号分隔有序 nodeId），扩容列宽
ALTER TABLE training_job ALTER COLUMN engine_job_id TYPE VARCHAR(255);
COMMENT ON COLUMN training_job.engine_job_id IS '作业定位：单节点 nodeId 或逗号分隔的 nodeId 列表（按 rank 排序）';
