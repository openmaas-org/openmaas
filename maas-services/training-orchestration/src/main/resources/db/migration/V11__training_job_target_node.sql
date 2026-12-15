-- 指定计算节点（可空；空=自动调度/多机自动编排）
ALTER TABLE training_job ADD COLUMN IF NOT EXISTS target_node_id VARCHAR(64);
COMMENT ON COLUMN training_job.target_node_id IS '指定计算节点 ID（单节点；空=自动）';
