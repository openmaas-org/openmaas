-- 独占租约：EXCLUSIVE_TASK 要求设备上无其他活跃租约；1b 压缩任务使用。
ALTER TABLE gpu_lease ADD COLUMN IF NOT EXISTS exclusive boolean NOT NULL DEFAULT false;
COMMENT ON COLUMN gpu_lease.exclusive IS '是否独占设备：true 时要求设备无其他活跃租约';
