-- P5.1：基础镜像转 DB 源 + 镜像结构档案（profile/layer/component）
ALTER TABLE base_image ADD COLUMN IF NOT EXISTS repository    VARCHAR(256);
ALTER TABLE base_image ADD COLUMN IF NOT EXISTS tag           VARCHAR(128);
ALTER TABLE base_image ADD COLUMN IF NOT EXISTS source_ref    VARCHAR(512);
ALTER TABLE base_image ADD COLUMN IF NOT EXISTS local_ref     VARCHAR(512);
ALTER TABLE base_image ADD COLUMN IF NOT EXISTS platforms_json TEXT;
ALTER TABLE base_image ADD COLUMN IF NOT EXISTS vendor        VARCHAR(32);
ALTER TABLE base_image ADD COLUMN IF NOT EXISTS accelerator   VARCHAR(32);
ALTER TABLE base_image ADD COLUMN IF NOT EXISTS status        VARCHAR(16) NOT NULL DEFAULT 'registered';
ALTER TABLE base_image ADD COLUMN IF NOT EXISTS scanned_at    TIMESTAMPTZ;
ALTER TABLE base_image ADD COLUMN IF NOT EXISTS updated_at    TIMESTAMPTZ;
ALTER TABLE base_image ADD COLUMN IF NOT EXISTS created_by    BIGINT;
ALTER TABLE base_image ADD COLUMN IF NOT EXISTS updated_by    BIGINT;
ALTER TABLE base_image ADD COLUMN IF NOT EXISTS deleted       SMALLINT NOT NULL DEFAULT 0;
ALTER TABLE base_image ADD COLUMN IF NOT EXISTS version       INTEGER NOT NULL DEFAULT 0;
DROP INDEX IF EXISTS uk_base_image_name;
CREATE UNIQUE INDEX IF NOT EXISTS uk_base_image_name ON base_image (name) WHERE deleted = 0;
COMMENT ON COLUMN base_image.source_ref IS '源端镜像全路径（如 docker.io/library/ubuntu:24.04@sha256:...）';
COMMENT ON COLUMN base_image.local_ref IS '本地仓库全路径（如 reg/maas/base/ubuntu:24.04@sha256:...）';
COMMENT ON COLUMN base_image.status IS '状态：registered/pulling/mirrored/failed';
COMMENT ON TABLE base_image IS '基础镜像目录（DB 为源，YAML 仅作初始种子）';

-- 镜像结构档案（基础镜像与产物共用；含 config/分层/构件/扫描）
CREATE TABLE IF NOT EXISTS image_profile (
    id              BIGINT PRIMARY KEY,
    tenant_id       BIGINT NOT NULL DEFAULT 0,
    subject_type    VARCHAR(16) NOT NULL,
    subject_id      BIGINT NOT NULL,
    repository      VARCHAR(256) NOT NULL,
    digest          VARCHAR(80) NOT NULL,
    media_type      VARCHAR(128),
    os              VARCHAR(32),
    architecture    VARCHAR(32),
    variant         VARCHAR(32),
    size_bytes      BIGINT,
    layer_count     INTEGER,
    config_json     TEXT,
    source_ref      VARCHAR(512),
    local_ref       VARCHAR(512),
    scan_status     VARCHAR(16) NOT NULL DEFAULT 'pending',
    scanner         VARCHAR(32),
    scanner_version VARCHAR(64),
    scanned_at      TIMESTAMPTZ,
    created_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at      TIMESTAMPTZ,
    deleted         SMALLINT NOT NULL DEFAULT 0
);
CREATE UNIQUE INDEX IF NOT EXISTS uk_image_profile_subject ON image_profile (subject_type, subject_id) WHERE deleted = 0;
CREATE INDEX IF NOT EXISTS idx_image_profile_digest ON image_profile (repository, digest);
COMMENT ON TABLE image_profile IS '镜像结构档案（config/分层/构件/扫描状态）';

CREATE TABLE IF NOT EXISTS image_layer (
    id          BIGINT PRIMARY KEY,
    profile_id  BIGINT NOT NULL,
    seq         INTEGER NOT NULL,
    digest      VARCHAR(80),
    size_bytes  BIGINT,
    media_type  VARCHAR(128),
    created_by  TEXT,
    empty_layer SMALLINT NOT NULL DEFAULT 0
);
CREATE INDEX IF NOT EXISTS idx_image_layer_profile ON image_layer (profile_id, seq);
COMMENT ON TABLE image_layer IS '镜像分层（来自 manifest + config history）';

CREATE TABLE IF NOT EXISTS image_component (
    id         BIGINT PRIMARY KEY,
    profile_id BIGINT NOT NULL,
    name       VARCHAR(256) NOT NULL,
    version    VARCHAR(128),
    type       VARCHAR(64),
    license    VARCHAR(128),
    purl       VARCHAR(512),
    source     VARCHAR(32)
);
CREATE INDEX IF NOT EXISTS idx_image_component_profile ON image_component (profile_id);
CREATE INDEX IF NOT EXISTS idx_image_component_name ON image_component (name);
COMMENT ON TABLE image_component IS '镜像构件（软件包，规范化便于跨镜像检索）';
