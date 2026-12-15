-- 训练任务状态新增 paused（暂停：运行时优雅停止并释放显存，可从检查点续跑）
COMMENT ON COLUMN training_job.status IS '状态: pending/queued/running/paused/succeeded/failed/cancelled，默认 pending';
