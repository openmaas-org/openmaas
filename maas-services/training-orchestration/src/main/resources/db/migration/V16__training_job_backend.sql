-- 训练后端透传（M0 收口）：新增可选 backend，向后兼容（仅加列，NULL 默认=按 gpuCount 推导）
ALTER TABLE training_job ADD COLUMN IF NOT EXISTS backend varchar(16);

COMMENT ON COLUMN training_job.backend IS '训练后端覆盖 auto/gpu/cpu/dry-run（空=按 gpuCount 推导：>0→auto，否则 cpu）';
