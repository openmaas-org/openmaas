-- 暂停模式：freeze=保留资源（短停）/ checkpoint=保存并释放（长停）
ALTER TABLE training_job ADD COLUMN IF NOT EXISTS pause_mode VARCHAR(16);
COMMENT ON COLUMN training_job.pause_mode IS '暂停模式: freeze=保留资源 / checkpoint=保存并释放';
