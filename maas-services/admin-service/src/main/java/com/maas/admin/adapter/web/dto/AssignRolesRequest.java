/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.admin.adapter.web.dto;

import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;

/** 分配角色请求。 */
@Schema(description = "分配角色请求")
public record AssignRolesRequest(@Schema(description = "角色码列表") List<String> roles) {
}
