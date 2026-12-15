-- 正常运维事件不默认告警：空闲卸载与模型文件缓存淘汰均由后台自动执行。
-- 保留规则以便管理员显式启用，但默认关闭，并闭环已有 firing 事件。
UPDATE gpu.gpu_alert_rule
SET enabled = 0, updated_at = now()
WHERE id IN (910001, 910002);

UPDATE gpu.gpu_alert_event
SET status = 'resolved', resolved_at = COALESCE(resolved_at, now())
WHERE rule_id IN (910001, 910002)
  AND status = 'firing';

COMMENT ON COLUMN gpu.gpu_alert_rule.metric IS
  '指标：util_percent/memory_utilization/temp_c/power_w/vram_used_bytes；事件：idle_unload_count/cache_eviction_count/guard_unload_count/observed_mismatch_count/known_resident_count（idle/cache 默认关闭）';
