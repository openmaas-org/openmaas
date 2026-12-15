/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.admin.app.dto;

/**
 * 更新租户命令（可空跳过）。
 *
 * @param name        名称
 * @param domain      登录域名
 * @param status      状态
 * @param quotaJson   配额 JSON
 * @param description 描述
 * @param defaultRole 默认角色码
 */
public record TenantUpdateCmd(String name, String domain, String status, String quotaJson,
                              String description, String defaultRole) {
}
