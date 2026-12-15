-- 模板版本发布轨迹：支持历史版本对比与回滚审计。
ALTER TABLE compression_plan_template_version
  ADD COLUMN IF NOT EXISTS published_at TIMESTAMPTZ,
  ADD COLUMN IF NOT EXISTS published_by BIGINT;
COMMENT ON COLUMN compression_plan_template_version.published_at IS '该版本发布时间；空表示仅草稿历史';
COMMENT ON COLUMN compression_plan_template_version.published_by IS '发布人用户 ID';
