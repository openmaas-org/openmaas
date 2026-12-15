-- 告警：通知渠道与作用范围（多租户）
ALTER TABLE gpu_alert_rule ADD COLUMN IF NOT EXISTS channel            VARCHAR(16) NOT NULL DEFAULT 'webhook';
ALTER TABLE gpu_alert_rule ADD COLUMN IF NOT EXISTS target             VARCHAR(512);
ALTER TABLE gpu_alert_rule ADD COLUMN IF NOT EXISTS scope              VARCHAR(16) NOT NULL DEFAULT 'all';
ALTER TABLE gpu_alert_rule ADD COLUMN IF NOT EXISTS scope_node_id      VARCHAR(64);
ALTER TABLE gpu_alert_rule ADD COLUMN IF NOT EXISTS scope_device_index INT;
UPDATE gpu_alert_rule SET target = webhook WHERE target IS NULL AND webhook IS NOT NULL;
COMMENT ON COLUMN gpu_alert_rule.channel IS '通知渠道：webhook/wecom/email';
COMMENT ON COLUMN gpu_alert_rule.target IS '通知目标：URL 或邮箱（逗号分隔）';
COMMENT ON COLUMN gpu_alert_rule.scope IS '作用范围：all/node/device';
COMMENT ON COLUMN gpu_alert_rule.scope_node_id IS '范围节点（scope=node/device）';
COMMENT ON COLUMN gpu_alert_rule.scope_device_index IS '范围卡序号（scope=device）';
