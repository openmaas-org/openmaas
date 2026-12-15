-- 图像生成任务软隐藏 / 重试血缘
ALTER TABLE imagegen_task ADD COLUMN hidden_at TIMESTAMPTZ;
ALTER TABLE imagegen_task ADD COLUMN hidden_by VARCHAR(64);
ALTER TABLE imagegen_task ADD COLUMN retry_of_task_id BIGINT;
COMMENT ON COLUMN imagegen_task.hidden_at IS '软隐藏时间；非空任务默认不出现在列表';
COMMENT ON COLUMN imagegen_task.hidden_by IS '执行隐藏的用户 ID/名称';
COMMENT ON COLUMN imagegen_task.retry_of_task_id IS '重试来源任务 ID；为空表示原始任务';
CREATE INDEX idx_imagegen_task_visible ON imagegen_task (tenant_id, created_at DESC) WHERE hidden_at IS NULL;
