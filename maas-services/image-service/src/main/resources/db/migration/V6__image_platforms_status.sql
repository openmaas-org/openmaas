-- P6.5：锁定摘要 / 发布时间 / 本地可用与平台集
ALTER TABLE base_image ADD COLUMN IF NOT EXISTS locked_digest   VARCHAR(80);
ALTER TABLE base_image ADD COLUMN IF NOT EXISTS published_at    TIMESTAMPTZ;
ALTER TABLE base_image ADD COLUMN IF NOT EXISTS local_available SMALLINT NOT NULL DEFAULT 0;
COMMENT ON COLUMN base_image.locked_digest IS '锁定摘要（目录/登记时固定的上游 digest）';
COMMENT ON COLUMN base_image.published_at IS '镜像发布时间（config.created）';
COMMENT ON COLUMN base_image.local_available IS '本地仓库是否可用（最近校验/拉取）';

ALTER TABLE image_profile ADD COLUMN IF NOT EXISTS published_at TIMESTAMPTZ;
COMMENT ON COLUMN image_profile.published_at IS '镜像发布时间（config.created）';
