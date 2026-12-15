-- P8.1：构件分类与 AI 特征
ALTER TABLE image_component ADD COLUMN IF NOT EXISTS ecosystem VARCHAR(32);
ALTER TABLE image_component ADD COLUMN IF NOT EXISTS category  VARCHAR(32);
COMMENT ON COLUMN image_component.ecosystem IS '生态：deb/apk/rpm/python/node/java/go/other';
COMMENT ON COLUMN image_component.category IS '分类：os/language/application';

CREATE TABLE IF NOT EXISTS image_feature (
    id         BIGINT PRIMARY KEY,
    profile_id BIGINT NOT NULL,
    key        VARCHAR(64) NOT NULL,
    value      VARCHAR(128),
    kind       VARCHAR(32),
    source     VARCHAR(32)
);
CREATE INDEX IF NOT EXISTS idx_image_feature_profile ON image_feature (profile_id);
CREATE INDEX IF NOT EXISTS idx_image_feature_key ON image_feature (key, value);
COMMENT ON TABLE image_feature IS '镜像 AI 特征（python/cuda/pytorch/role 等，用于匹配）';
