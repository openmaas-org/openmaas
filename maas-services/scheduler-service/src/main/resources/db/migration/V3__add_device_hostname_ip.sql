-- AI-MaaS - AI Model as a Service Platform
-- Copyright (c) 2026 清如许 <solomonxu@163.com>
-- SPDX-License-Identifier: Apache-2.0
--
-- V3：gpu_device 增加主机名与 IP（节点级展示信息，随 GPU_REGISTER/REPORT 上报）

ALTER TABLE gpu.gpu_device ADD COLUMN hostname VARCHAR(128);
ALTER TABLE gpu.gpu_device ADD COLUMN ip_address VARCHAR(45);

COMMENT ON COLUMN gpu.gpu_device.hostname   IS '主机名（节点级，随 GPU_REGISTER/REPORT 上报）';
COMMENT ON COLUMN gpu.gpu_device.ip_address IS 'IP 地址（支持 IPv4/IPv6，节点级）';
