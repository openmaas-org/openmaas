-- GPU 容器快照：记录最近一次 GPU_REPORT 上报的容器/组件及 GPU 活跃 PID
ALTER TABLE gpu_device ADD COLUMN IF NOT EXISTS containers_json JSONB NOT NULL DEFAULT '[]'::jsonb;
COMMENT ON COLUMN gpu_device.containers_json IS '最近一次上报的容器快照（容器名/组件/任务/运行时/GPU 活跃 PID），JSON 数组';
