-- AI-MaaS - AI Model as a Service Platform
-- Copyright (c) 2026 清如许 <solomonxu@163.com>
-- SPDX-License-Identifier: Apache-2.0
--
-- V3：成本单位由「分」统一为「元」（含历史数据换算：分 → 元）

-- 1) 用量表列改名并换算
ALTER TABLE usage_daily RENAME COLUMN cost_cents TO cost_yuan;
UPDATE usage_daily SET cost_yuan = cost_yuan / 100;
COMMENT ON COLUMN usage_daily.cost_yuan IS '成本（元）';

-- 2) 系统设置：quota.default.cost_cents → quota.default.cost_yuan
INSERT INTO system_setting (id, tenant_id, config_key, config_value, encrypted, updated_at)
SELECT (SELECT coalesce(max(id), 0) FROM system_setting) + row_number() OVER (), tenant_id,
       'quota.default.cost_yuan', ((config_value)::numeric / 100)::text, false, now()
FROM system_setting WHERE config_key = 'quota.default.cost_cents'
ON CONFLICT (tenant_id, config_key) DO UPDATE
    SET config_value = EXCLUDED.config_value, updated_at = now();
DELETE FROM system_setting WHERE config_key = 'quota.default.cost_cents';

-- 3) 系统设置：单价 *_cents → *_yuan
INSERT INTO system_setting (id, tenant_id, config_key, config_value, encrypted, updated_at)
SELECT (SELECT coalesce(max(id), 0) FROM system_setting) + row_number() OVER (), tenant_id,
       replace(config_key, '_cents', '_yuan'), ((config_value)::numeric / 100)::text, false, now()
FROM system_setting WHERE config_key IN (
    'price.assistant.call_cents', 'price.assistant.token_k_cents',
    'price.training.hour_cents', 'price.gpu.hour_cents')
ON CONFLICT (tenant_id, config_key) DO UPDATE
    SET config_value = EXCLUDED.config_value, updated_at = now();
DELETE FROM system_setting WHERE config_key IN (
    'price.assistant.call_cents', 'price.assistant.token_k_cents',
    'price.training.hour_cents', 'price.gpu.hour_cents');

-- 4) 租户 quota_json：monthlyCostCents → monthlyCostYuan（换为元）
UPDATE tenant
SET quota_json = (quota_json - 'monthlyCostCents')
        || jsonb_build_object('monthlyCostYuan',
               ((quota_json ->> 'monthlyCostCents')::numeric / 100))
WHERE quota_json ? 'monthlyCostCents';
