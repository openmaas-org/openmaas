-- =============================================================
-- V3__add_training_job_mode_precision.sql
-- 用途：训练任务记录运行时上报的执行模式与精度（Phase 3）
--   mode: dry-run / cpu / rocm-gpu / cuda-gpu
--   precision: bf16 / fp16 / fp32
-- =============================================================

ALTER TABLE training_job ADD COLUMN mode      VARCHAR(16);
ALTER TABLE training_job ADD COLUMN precision VARCHAR(16);

COMMENT ON COLUMN training_job.mode      IS '运行模式: dry-run/cpu/rocm-gpu/cuda-gpu（运行时上报）';
COMMENT ON COLUMN training_job.precision IS '训练精度: bf16/fp16/fp32（运行时上报）';
