-- B1：构建任务触发来源与发起人
ALTER TABLE image.build_task ADD COLUMN IF NOT EXISTS source VARCHAR(16) NOT NULL DEFAULT 'manual';
ALTER TABLE image.build_task ADD COLUMN IF NOT EXISTS actor VARCHAR(64);
COMMENT ON COLUMN image.build_task.source IS '触发来源：manual|ci|assistant|schedule';
COMMENT ON COLUMN image.build_task.actor IS '发起人（用户名/系统）';
UPDATE image.build_task SET source = 'manual' WHERE source IS NULL;
UPDATE image.build_task SET actor = 'system' WHERE actor IS NULL;
CREATE INDEX IF NOT EXISTS idx_build_task_source ON image.build_task (source);
