-- 设备级未纳管基线：经管理员确认后用于 iGPU/系统保留显存
ALTER TABLE gpu_device ADD COLUMN IF NOT EXISTS unmanaged_allowance_mb BIGINT NOT NULL DEFAULT 0;
COMMENT ON COLUMN gpu_device.unmanaged_allowance_mb IS '管理员确认的设备级未纳管基线（MiB）；只抵扣设备级无进程占用，不隐藏容器未纳管项';
