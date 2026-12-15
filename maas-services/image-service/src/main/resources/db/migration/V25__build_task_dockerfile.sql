-- D2：构建生成的 Dockerfile（快照）
ALTER TABLE image.build_task ADD COLUMN IF NOT EXISTS dockerfile TEXT;
COMMENT ON COLUMN image.build_task.dockerfile IS '本次构建生成的 Dockerfile 快照';
