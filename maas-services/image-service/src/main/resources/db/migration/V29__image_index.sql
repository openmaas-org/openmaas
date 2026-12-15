-- M2-b 产物索引：按 images/{role}/{tag}/ 归档并可检索（manifest/SBOM/扫描报告）。
CREATE TABLE IF NOT EXISTS image.image_index (
    id               BIGINT PRIMARY KEY,
    tenant_id        BIGINT       NOT NULL DEFAULT 0,
    artifact_id      BIGINT       NOT NULL,
    role             VARCHAR(32),
    vendor           VARCHAR(32),
    repository       VARCHAR(255),
    tag              VARCHAR(128),
    digest           VARCHAR(128),
    platforms_json   TEXT,
    size_bytes       BIGINT,
    manifest_key     VARCHAR(512),
    sbom_key         VARCHAR(512),
    scan_key         VARCHAR(512),
    meta_key         VARCHAR(512),
    disposition      VARCHAR(16),
    critical_count   INT          NOT NULL DEFAULT 0,
    high_count       INT          NOT NULL DEFAULT 0,
    medium_count     INT          NOT NULL DEFAULT 0,
    low_count        INT          NOT NULL DEFAULT 0,
    built_at         TIMESTAMPTZ,
    created_at       TIMESTAMPTZ  NOT NULL DEFAULT now(),
    deleted          INT          NOT NULL DEFAULT 0,
    CONSTRAINT uk_image_index_artifact UNIQUE (artifact_id)
);
CREATE INDEX IF NOT EXISTS idx_image_index_role_tag ON image.image_index (role, tag);
CREATE INDEX IF NOT EXISTS idx_image_index_disposition ON image.image_index (disposition);
COMMENT ON TABLE image.image_index IS '镜像产物索引（images/{role}/{tag}/ 归档：manifest/SBOM/扫描报告）';
COMMENT ON COLUMN image.image_index.role IS '镜像角色 train/eval/infer/compress（来自 labels maas.role）';
COMMENT ON COLUMN image.image_index.manifest_key IS '对象存储 manifest 索引键 images/{role}/{tag}/manifest.json';
COMMENT ON COLUMN image.image_index.sbom_key IS 'SBOM 键 images/{role}/{tag}/sbom.cdx.json';
COMMENT ON COLUMN image.image_index.scan_key IS '扫描报告键 images/{role}/{tag}/scan.json';
COMMENT ON COLUMN image.image_index.meta_key IS '元数据键 images/{role}/{tag}/meta.json';
