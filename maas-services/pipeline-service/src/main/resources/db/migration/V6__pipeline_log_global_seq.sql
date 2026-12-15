-- =============================================================
-- V6__pipeline_log_global_seq.sql
-- 用途：日志序号改为运行内全局递增，支持 SSE 单游标
-- =============================================================

ALTER TABLE pipeline_run_log DROP CONSTRAINT IF EXISTS uk_pipeline_log_run_stage_seq;

-- 旧数据按创建时间重排为运行内全局序号，避免跨阶段重复 seq 导致唯一约束失败。
WITH ranked AS (
    SELECT id, row_number() OVER (PARTITION BY run_id ORDER BY created_at, id) AS new_seq
    FROM pipeline_run_log
)
UPDATE pipeline_run_log l
SET seq = r.new_seq
FROM ranked r
WHERE l.id = r.id;

ALTER TABLE pipeline_run_log ADD CONSTRAINT uk_pipeline_log_run_seq UNIQUE (run_id, seq);

COMMENT ON COLUMN pipeline_run_log.seq IS '运行内递增序号（跨阶段全局）';
