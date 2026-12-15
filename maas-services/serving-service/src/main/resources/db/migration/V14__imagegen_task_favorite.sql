ALTER TABLE imagegen_task ADD COLUMN favorite BOOLEAN NOT NULL DEFAULT false;
COMMENT ON COLUMN imagegen_task.favorite IS '收藏/优质结果标记';
CREATE INDEX idx_imagegen_task_favorite ON imagegen_task (tenant_id, created_at DESC) WHERE favorite = true;
