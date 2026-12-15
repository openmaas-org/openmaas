-- 进程终止：gpu_device 记录当前卡上进程 PID（agent 上报）
ALTER TABLE gpu_device ADD COLUMN IF NOT EXISTS pids BIGINT[];
COMMENT ON COLUMN gpu_device.pids IS '当前卡上占用进程 PID（用于进程终止校验）';
