-- 一致性：按 repository 重写 local_ref（保留 registry 主机与 @digest）
UPDATE base_image
SET local_ref = substring(local_ref from '^[^/]+') || '/' || repository || ':' || tag
    || CASE WHEN digest IS NOT NULL AND digest <> '' THEN '@' || digest ELSE '' END
WHERE deleted = 0
  AND local_ref IS NOT NULL
  AND local_ref LIKE '%/maas/base/%'
  AND repository LIKE 'public/%';
