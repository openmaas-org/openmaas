-- GPU 租约排队/孤儿事件默认告警；队列超时表示任务在最大等待时间内未获显存准入。
INSERT INTO gpu_alert_rule
  (id, tenant_id, name, metric, operator, threshold, duration_seconds, severity,
   channel, target, scope, enabled, created_at, updated_at)
VALUES
  (910006, 0, 'GPU 租约排队超时', 'lease_timeout_count', '>', 0, 300, 'warning',
   'webhook', NULL, 'all', 1, now(), now()),
  (910007, 0, 'GPU 孤儿租约', 'orphaned_count', '>', 0, 300, 'warning',
   'webhook', NULL, 'all', 1, now(), now())
ON CONFLICT (id) DO NOTHING;

COMMENT ON COLUMN gpu.gpu_alert_rule.metric IS
  '指标：util_percent/memory_utilization/temp_c/power_w/vram_used_bytes；事件：idle_unload_count/cache_eviction_count/guard_unload_count/observed_mismatch_count/known_resident_count/lease_timeout_count/orphaned_count（idle/cache 默认关闭）';
