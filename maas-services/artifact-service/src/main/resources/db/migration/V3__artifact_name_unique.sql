-- =============================================================
-- V3__artifact_name_unique.sql
-- 用途：制品名同租户唯一（未删除）；先对现存重名追加 -vN 再建唯一索引。
-- =============================================================

WITH dup AS (
  SELECT id,
         name,
         ROW_NUMBER() OVER (PARTITION BY tenant_id, name ORDER BY created_at, id) AS rn
  FROM model_artifact
  WHERE deleted = 0
)
UPDATE model_artifact m
SET name = m.name || '-v' || d.rn
FROM dup d
WHERE m.id = d.id AND d.rn > 1;

CREATE UNIQUE INDEX IF NOT EXISTS uq_model_artifact_name
  ON model_artifact (tenant_id, name) WHERE deleted = 0;
COMMENT ON INDEX uq_model_artifact_name IS '制品名同租户唯一（排除软删）';
