-- 图像生成任务创建者（体验审计与 GPU 额度归属）
ALTER TABLE imagegen_task ADD COLUMN IF NOT EXISTS created_by VARCHAR(64);
ALTER TABLE imagegen_task ADD COLUMN IF NOT EXISTS created_by_name VARCHAR(64);

COMMENT ON COLUMN imagegen_task.created_by      IS '创建者用户 ID（JWT subject）';
COMMENT ON COLUMN imagegen_task.created_by_name IS '创建者登录名';
