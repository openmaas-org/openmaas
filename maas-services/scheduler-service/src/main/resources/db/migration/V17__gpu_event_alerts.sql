-- 默认事件告警规则：空闲卸载 / 缓存淘汰 / guard 卸载 / observedMb 偏差
INSERT INTO gpu_alert_rule
  (id, tenant_id, name, metric, operator, threshold, duration_seconds, severity,
   channel, target, scope, enabled, created_at, updated_at)
VALUES
  (910001, 0, '空闲卸载事件', 'idle_unload_count', '>', 0, 300, 'info',
   'webhook', NULL, 'all', 1, now(), now()),
  (910002, 0, '缓存淘汰事件', 'cache_eviction_count', '>', 0, 300, 'info',
   'webhook', NULL, 'all', 1, now(), now()),
  (910003, 0, 'Guard 卸载未登记模型', 'guard_unload_count', '>', 0, 60, 'warning',
   'webhook', NULL, 'all', 1, now(), now()),
  (910004, 0, 'observedMb 与实际释放偏差', 'observed_mismatch_count', '>', 0, 60, 'warning',
   'webhook', NULL, 'all', 1, now(), now())
ON CONFLICT (id) DO NOTHING;
COMMENT ON COLUMN gpu_alert_rule.metric IS '指标：util_percent/memory_utilization/temp_c/power_w/vram_used_bytes；事件：idle_unload_count/cache_eviction_count/guard_unload_count/observed_mismatch_count';
