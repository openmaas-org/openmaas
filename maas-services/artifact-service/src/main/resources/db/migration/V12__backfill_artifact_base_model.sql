-- =============================================================
-- V12__backfill_artifact_base_model.sql
-- 用途：压缩链中间制品缺失 base_model_id 时从父制品回填。
-- =============================================================

UPDATE artifact.model_artifact child
SET base_model_id = parent.base_model_id
FROM artifact.model_artifact parent
WHERE child.parent_artifact_id = parent.id
  AND child.base_model_id IS NULL
  AND parent.base_model_id IS NOT NULL;
