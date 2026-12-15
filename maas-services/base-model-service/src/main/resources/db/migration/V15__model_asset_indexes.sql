-- =============================================================
-- V15__model_asset_indexes.sql
-- 用途：收尾扫描/拉取任务 列表与 metrics 查询索引（近 N 天状态分布、最近任务、历史）
-- 说明：仅补齐缺失索引，不改表结构；CREATE INDEX IF NOT EXISTS 幂等。
-- =============================================================

-- 变体资产：metrics 状态分布（tenant + created_at 范围 + status 分组）
CREATE INDEX IF NOT EXISTS idx_asset_variant_tenant_created_status
  ON model_asset_variant (tenant_id, created_at, status)
  WHERE deleted = 0;
COMMENT ON INDEX idx_asset_variant_tenant_created_status IS '变体资产按租户+时间+状态（资产健康 metrics）';

-- 变体事件：按变体查询（scan-detail/详情页事件时间线）
CREATE INDEX IF NOT EXISTS idx_model_asset_event_variant
  ON model_asset_variant_event (variant, created_at);
COMMENT ON INDEX idx_model_asset_event_variant IS '变体事件按变体+时间（事件时间线）';

-- 扫描任务：metrics 状态分布
CREATE INDEX IF NOT EXISTS idx_scan_task_tenant_created_status
  ON model_asset_scan_task (tenant_id, created_at, status)
  WHERE deleted = 0;
COMMENT ON INDEX idx_scan_task_tenant_created_status IS '扫描任务按租户+时间+状态（扫描耗时 metrics）';

-- 扫描任务：最近一次任务（详情页常驻面板）
CREATE INDEX IF NOT EXISTS idx_scan_task_model_created
  ON model_asset_scan_task (base_model_id, created_at DESC)
  WHERE deleted = 0;
COMMENT ON INDEX idx_scan_task_model_created IS '扫描任务按基模取最近一次';

-- 拉取任务：列表（按租户+时间倒序）
CREATE INDEX IF NOT EXISTS idx_pull_task_tenant_created
  ON model_pull_task (tenant_id, created_at DESC)
  WHERE deleted = 0;
COMMENT ON INDEX idx_pull_task_tenant_created IS '拉取任务列表按租户+时间倒序';

-- 拉取任务：某基模历史（按基模+时间倒序）
CREATE INDEX IF NOT EXISTS idx_pull_task_model_created
  ON model_pull_task (base_model_id, created_at DESC)
  WHERE deleted = 0;
COMMENT ON INDEX idx_pull_task_model_created IS '某基模拉取历史按时间倒序';

-- 看门狗：进行中/失败任务扫描（status + started_at/finished_at）
CREATE INDEX IF NOT EXISTS idx_pull_task_status_started
  ON model_pull_task (status, started_at)
  WHERE deleted = 0;
COMMENT ON INDEX idx_pull_task_status_started IS '拉取任务看门狗（status+started_at）';

CREATE INDEX IF NOT EXISTS idx_scan_task_status_finished
  ON model_asset_scan_task (status, finished_at)
  WHERE deleted = 0;
COMMENT ON INDEX idx_scan_task_status_finished IS '扫描任务看门狗（status+finished_at）';
