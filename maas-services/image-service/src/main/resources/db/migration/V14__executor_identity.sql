-- 执行器标识：基础镜像拉取（image-service 实例）与镜像构建（builder 名称）
ALTER TABLE image_pull_task ADD COLUMN IF NOT EXISTS executor_id   VARCHAR(128);
ALTER TABLE image_pull_task ADD COLUMN IF NOT EXISTS executor_host VARCHAR(128);
COMMENT ON COLUMN image_pull_task.executor_id   IS '执行拉取的 image-service 实例标识';
COMMENT ON COLUMN image_pull_task.executor_host IS '执行实例所在主机/节点';

ALTER TABLE image_pull_log  ADD COLUMN IF NOT EXISTS source VARCHAR(128);
COMMENT ON COLUMN image_pull_log.source IS '执行器标识（image-service 实例）';

ALTER TABLE build_task ADD COLUMN IF NOT EXISTS builder_name VARCHAR(128);
COMMENT ON COLUMN build_task.builder_name IS '执行构建的 image-builder 名称';
