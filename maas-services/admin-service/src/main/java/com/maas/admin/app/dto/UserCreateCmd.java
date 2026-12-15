/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.admin.app.dto;

import java.util.List;

/**
 * 创建用户命令。
 *
 * @param tenantId      租户 ID
 * @param username      登录名
 * @param displayName   显示名
 * @param email         邮箱
 * @param description   描述
 * @param password      初始密码
 * @param roles         角色码
 * @param platformAdmin 是否平台管理员
 */
public record UserCreateCmd(Long tenantId, String username, String displayName, String email,
                            String description, String password, List<String> roles,
                            Boolean platformAdmin) {
}
