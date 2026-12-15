-- F7b（ADR-0012）：构建产物仓库（构建间依赖关联）
ALTER TABLE image.build_task ADD COLUMN IF NOT EXISTS output_repository VARCHAR(256);
COMMENT ON COLUMN image.build_task.output_repository IS '本任务产物仓库（spec.output.namespace/repository），用于构建间依赖';
CREATE INDEX IF NOT EXISTS idx_build_task_output_repo ON image.build_task (output_repository);
