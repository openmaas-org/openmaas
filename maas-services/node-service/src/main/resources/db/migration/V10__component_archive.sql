-- =============================================================
-- V10__component_archive.sql
-- 用途：组件/作业归档字段；恢复此前被自动逻辑删除的历史作业记录
-- =============================================================

ALTER TABLE node_component ADD COLUMN IF NOT EXISTS archived_at TIMESTAMPTZ;
COMMENT ON COLUMN node_component.archived_at IS '归档时间；非空表示仅保留历史记录，不参与活跃组件列表';

-- 历史作业记录此前由 24h 归档任务逻辑删除；改为归档状态，保留可查询性。
UPDATE node_component
SET archived_at = COALESCE(updated_at, now()),
    deleted = 0
WHERE deleted = 1
  AND (LOWER(name) LIKE '%job-%' OR COALESCE(restart_policy, '') = 'no')
  AND id = (
    SELECT MAX(candidate.id) FROM node_component candidate
    WHERE candidate.component_id = node_component.component_id
      AND candidate.deleted = 1
  )
  AND NOT EXISTS (
    SELECT 1 FROM node_component active
    WHERE active.component_id = node_component.component_id
      AND active.deleted = 0
  );
