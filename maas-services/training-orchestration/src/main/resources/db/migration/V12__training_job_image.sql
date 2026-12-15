-- 运行时容器镜像（派发时按节点 vendor 解析写入）与用户覆盖镜像
ALTER TABLE training_job ADD COLUMN IF NOT EXISTS runtime_image VARCHAR(255);
ALTER TABLE training_job ADD COLUMN IF NOT EXISTS image_override VARCHAR(255);
COMMENT ON COLUMN training_job.runtime_image IS '运行时容器镜像（按节点 vendor + 配方解析）';
COMMENT ON COLUMN training_job.image_override IS '用户指定的覆盖镜像（可空）';
