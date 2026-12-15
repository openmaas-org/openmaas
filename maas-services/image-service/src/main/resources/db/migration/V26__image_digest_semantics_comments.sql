-- =============================================================
-- V26: 镜像摘要语义注释统一（digest-semantics-audit）
-- 明确各 digest 列的语义：本地可寻址摘要 vs 上游源摘要 vs 子平台摘要。
-- =============================================================

COMMENT ON COLUMN base_image.digest IS '本地 registry 可寻址摘要（多架构为 index 摘要）；未本地化时为目录占位摘要';
COMMENT ON COLUMN base_image.locked_digest IS '上游源摘要（目录/登记时锁定，用于变更比对）';
COMMENT ON COLUMN base_image.local_ref IS '本地全路径引用 host/repo:tag@本地摘要';
COMMENT ON COLUMN base_image.source_ref IS '上游全路径引用（含 @sha256）';

COMMENT ON COLUMN image_artifact.repository IS '完整引用（含 registry host 与 tag）；进入 registry 前需归一化去 host/tag';
COMMENT ON COLUMN image_artifact.digest IS '本地 registry manifest/index 摘要（禁止 config digest）';

COMMENT ON COLUMN image_profile.digest IS '结构档案摘要；多架构时为平台子 manifest 摘要（非 index）';
COMMENT ON COLUMN image_profile.local_ref IS '本地全路径引用（来自 base_image.local_ref）';

COMMENT ON COLUMN build_task.image_digest IS '产物本地 manifest/index 摘要';
COMMENT ON COLUMN build_task.dependency_digests IS '依赖锁定摘要列表（本地 registry 摘要优先）';
