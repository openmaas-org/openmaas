-- =============================================================
-- V27: 产物仓库去 tag + 结构档案子平台摘要（Phase F）
--  1) image_artifact 增 tag 列，repository 去 tag（保留 host），回填历史数据
--  2) image_profile 增 platform_digests，digest 统一为 index 摘要
-- =============================================================

-- 1) image_artifact
ALTER TABLE image_artifact ADD COLUMN IF NOT EXISTS tag VARCHAR(64);

-- 先删除旧唯一索引，避免去 tag 过程中同一 (repo,digest) 冲突
DROP INDEX IF EXISTS uk_image_artifact_digest;

UPDATE image_artifact SET
    tag = CASE WHEN repository ~ ':[^/:]+$' THEN substring(repository from '([^/:]+)$') ELSE NULL END,
    repository = CASE WHEN repository ~ ':[^/:]+$' THEN regexp_replace(repository, ':[^/:]+$', '') ELSE repository END
WHERE repository ~ ':[^/:]+$';

COMMENT ON COLUMN image_artifact.repository IS '仓库路径（含 registry host，不含 tag）；进入 registry 前归一化去 host';
COMMENT ON COLUMN image_artifact.tag IS '镜像 tag';

-- 去 tag 后同一内容可对应多个 tag，唯一键需含 tag（避免不同构建行冲突）
CREATE UNIQUE INDEX IF NOT EXISTS uk_image_artifact_digest
    ON image_artifact (tenant_id, repository, digest, COALESCE(tag, '')) WHERE deleted = 0;

-- 2) image_profile
ALTER TABLE image_profile ADD COLUMN IF NOT EXISTS platform_digests TEXT;
COMMENT ON COLUMN image_profile.digest IS '结构档案摘要，统一为 index 摘要';
COMMENT ON COLUMN image_profile.platform_digests IS '多架构平台子 manifest 摘要（JSON 数组，可空）';
