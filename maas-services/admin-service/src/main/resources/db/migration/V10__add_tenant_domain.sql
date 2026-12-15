-- AI-MaaS - AI Model as a Service Platform
-- Copyright (c) 2026 清如许 <solomonxu@163.com>
-- SPDX-License-Identifier: Apache-2.0
--
-- V10：租户域名（多租户登录预留）

ALTER TABLE tenant ADD COLUMN IF NOT EXISTS domain VARCHAR(255);
COMMENT ON COLUMN tenant.domain IS '租户登录域名（可空；唯一）';
CREATE UNIQUE INDEX IF NOT EXISTS uk_tenant_domain ON tenant (domain) WHERE domain IS NOT NULL;
COMMENT ON INDEX uk_tenant_domain IS '租户登录域名唯一（空值不参与）';
