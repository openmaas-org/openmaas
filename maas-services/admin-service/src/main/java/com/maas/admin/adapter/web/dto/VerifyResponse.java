/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.admin.adapter.web.dto;

/**
 * 内部登录校验响应。
 *
 * @param userId             用户 ID
 * @param username           登录名
 * @param role               生效角色
 * @param tenantId           租户
 * @param mustChangePassword 是否需改密
 */
public record VerifyResponse(Long userId, String username, String role, Long tenantId,
                             boolean mustChangePassword) {
}
