/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.admin.app.dto;

/**
 * 创建租户命令。
 *
 * @param code        租户编码
 * @param domain      登录域名
 * @param name        名称
 * @param description 描述
 * @param quotaJson   配额 JSON
 * @param defaultRole 新用户默认角色码
 */
public record TenantCreateCmd(String code, String domain, String name, String description,
                              String quotaJson, String defaultRole) {
}
