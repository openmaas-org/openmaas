-- 图像生成任务资产地址（ADR-0019 TASK_ASSIGN 需要 baseModelUri/adapterUri）
ALTER TABLE imagegen_task ADD COLUMN IF NOT EXISTS base_model_uri VARCHAR(512);
ALTER TABLE imagegen_task ADD COLUMN IF NOT EXISTS adapter_uri VARCHAR(512);

COMMENT ON COLUMN imagegen_task.base_model_uri IS '基模 s3:// 前缀（平台受控地址）';
COMMENT ON COLUMN imagegen_task.adapter_uri IS 'LoRA/adapter s3:// 前缀（可空）';
