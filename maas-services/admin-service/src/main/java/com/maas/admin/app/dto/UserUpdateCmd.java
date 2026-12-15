/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.admin.app.dto;

import java.util.List;

/**
 * 更新用户命令（可空字段跳过）。
 *
 * @param displayName 显示名
 * @param email       邮箱
 * @param description 描述
 * @param status      状态
 * @param roles       角色码（非空则覆盖）
 */
public record UserUpdateCmd(String displayName, String email, String description, String status,
                            List<String> roles) {
}
