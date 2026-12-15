-- 进程终止：gpu_allocation 记录占用进程 PID，供终止校验/审计
ALTER TABLE gpu_allocation ADD COLUMN IF NOT EXISTS pids BIGINT[];
COMMENT ON COLUMN gpu_allocation.pids IS '占用该分配的进程 PID（进程终止校验/审计）';
