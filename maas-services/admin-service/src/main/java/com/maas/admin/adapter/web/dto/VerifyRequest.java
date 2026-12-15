/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.admin.adapter.web.dto;

/**
 * 内部登录校验请求。
 *
 * @param tenantId     租户 ID（tenantCode/tenantDomain 为空时使用）
 * @param tenantCode   租户编码（可空）
 * @param tenantDomain 租户登录域名（可空）
 * @param username     登录名
 * @param password     密码
 */
public record VerifyRequest(Long tenantId, String tenantCode, String tenantDomain,
                            String username, String password) {
}
