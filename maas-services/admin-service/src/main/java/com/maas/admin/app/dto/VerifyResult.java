/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.admin.app.dto;

/**
 * 登录校验结果。
 *
 * @param userId             用户 ID
 * @param username           登录名
 * @param role               生效角色码
 * @param tenantId           租户 ID
 * @param mustChangePassword 是否需改密
 */
public record VerifyResult(Long userId, String username, String role, Long tenantId,
                           boolean mustChangePassword) {
}
