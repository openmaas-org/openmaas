-- AI-MaaS - AI Model as a Service Platform
-- Copyright (c) 2026 清如许 <solomonxu@163.com>
-- SPDX-License-Identifier: Apache-2.0
--
-- V21：告警邮件上下文快照；恢复邮件复用触发时的证据，避免现场数据丢失

ALTER TABLE gpu.gpu_alert_event ADD COLUMN IF NOT EXISTS context_json JSONB;
COMMENT ON COLUMN gpu.gpu_alert_event.context_json IS '告警触发/恢复邮件上下文快照（节点、影响、证据、链接）';
