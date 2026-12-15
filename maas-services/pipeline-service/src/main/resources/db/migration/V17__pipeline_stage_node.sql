-- =============================================================
-- V17__pipeline_stage_node.sql
-- 用途：记录阶段实际执行节点，便于详情页展示当前/历史节点
-- =============================================================

ALTER TABLE pipeline_stage ADD COLUMN node_id VARCHAR(64);
COMMENT ON COLUMN pipeline_stage.node_id IS '阶段实际执行节点 ID；空=平台服务或未调度';

CREATE INDEX idx_pipeline_stage_node ON pipeline_stage (node_id);
