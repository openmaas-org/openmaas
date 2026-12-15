-- M2-c 底座扇出重建：记录镜像产物对基础镜像（repository+digest）的依赖，供底座 digest 变更时批量重入队。
CREATE TABLE IF NOT EXISTS image.image_dependency (
    id                BIGINT PRIMARY KEY,
    tenant_id         BIGINT       NOT NULL DEFAULT 0,
    artifact_id       BIGINT,
    build_id          BIGINT,
    spec_id           BIGINT,
    spec_json         TEXT,
    output_repository VARCHAR(255),
    output_tag        VARCHAR(128),
    base_repository   VARCHAR(255),
    base_digest       VARCHAR(128),
    created_at        TIMESTAMPTZ  NOT NULL DEFAULT now()
);
CREATE INDEX IF NOT EXISTS idx_image_dep_base ON image.image_dependency (base_repository, base_digest);
CREATE INDEX IF NOT EXISTS idx_image_dep_artifact ON image.image_dependency (artifact_id);
COMMENT ON TABLE image.image_dependency IS '镜像产物对基础镜像的依赖（M2-c 扇出重建）';
COMMENT ON COLUMN image.image_dependency.spec_json IS '构建时规约快照（扇出时仅重写 baseImageDigest）';
COMMENT ON COLUMN image.image_dependency.base_repository IS '底座仓库（本地规范化引用，无 tag）';
COMMENT ON COLUMN image.image_dependency.base_digest IS '构建时锁定的底座摘要';
