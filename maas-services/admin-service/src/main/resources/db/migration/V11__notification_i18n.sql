-- 通知国际化：新增标题/内容 i18n key 与参数，前端按 key 本地化。
ALTER TABLE notification ADD COLUMN IF NOT EXISTS title_key VARCHAR(120);
ALTER TABLE notification ADD COLUMN IF NOT EXISTS content_key VARCHAR(160);
ALTER TABLE notification ADD COLUMN IF NOT EXISTS params_json TEXT;
COMMENT ON COLUMN notification.title_key IS '标题 i18n key，可空（空则用 title 原文）';
COMMENT ON COLUMN notification.content_key IS '内容 i18n key，可空（空则用 content 原文）';
COMMENT ON COLUMN notification.params_json IS 'i18n 插值参数 JSON，可空';
