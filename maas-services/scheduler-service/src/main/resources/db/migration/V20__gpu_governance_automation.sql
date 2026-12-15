-- GPU 治理自动化：已知驻留事件告警默认规则
INSERT INTO gpu_alert_rule
  (id, tenant_id, name, metric, operator, threshold, duration_seconds, severity,
   channel, target, scope, enabled, created_at, updated_at)
VALUES
  (910005, 0, '已知驻留未绑定租约', 'known_resident_count', '>', 0, 300, 'warning',
   'webhook', NULL, 'all', 1, now(), now())
ON CONFLICT (id) DO NOTHING;
