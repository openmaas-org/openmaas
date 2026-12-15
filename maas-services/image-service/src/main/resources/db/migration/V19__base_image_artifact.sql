-- 数据制品标记（如 trivy-db/java-db：OCI artifact，非容器镜像，不可扫描）
ALTER TABLE image.base_image ADD COLUMN IF NOT EXISTS artifact BOOLEAN NOT NULL DEFAULT false;
COMMENT ON COLUMN image.base_image.artifact IS '是否数据制品（非容器镜像，不支持结构/安全扫描）';
