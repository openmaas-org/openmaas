-- 构建执行器主机名（节点名）
ALTER TABLE build_task ADD COLUMN IF NOT EXISTS builder_host VARCHAR(128);
COMMENT ON COLUMN build_task.builder_host IS '执行构建的 image-builder 主机/节点名';
