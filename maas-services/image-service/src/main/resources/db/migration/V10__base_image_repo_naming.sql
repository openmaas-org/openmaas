-- 基础镜像仓库路径归一化：maas/base/<name> → public/base/<category>/<name>（引擎 → public/engine/<name>）
-- 仅迁移分类已知的目录条目；未知分类保留，待重新登记/镜像
UPDATE base_image
SET repository = 'public/'
    || CASE WHEN category IN ('engine', 'inference') THEN 'engine' ELSE 'base/' || category END
    || '/' || split_part(regexp_replace(source_ref, '^.*/', ''), ':', 1)
WHERE deleted = 0
  AND repository LIKE 'maas/base/%'
  AND category IN ('os', 'hardware', 'framework', 'runtime', 'engine', 'inference');
