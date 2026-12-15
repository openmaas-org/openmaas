-- AI-MaaS - AI Model as a Service Platform
-- Copyright (c) 2026 清如许 <solomonxu@163.com>
-- SPDX-License-Identifier: Apache-2.0
--
-- V11：角色模型范围显式化（平台/租户默认/External）

ALTER TABLE chat_agent_profile ADD COLUMN model_scope VARCHAR(16) NOT NULL DEFAULT 'TENANT_DEFAULT';
UPDATE chat_agent_profile
SET model_scope = CASE WHEN model_profile_id IS NULL THEN 'TENANT_DEFAULT' ELSE 'EXTERNAL' END;
COMMENT ON COLUMN chat_agent_profile.model_scope IS '模型范围：PLATFORM / TENANT_DEFAULT / EXTERNAL';
