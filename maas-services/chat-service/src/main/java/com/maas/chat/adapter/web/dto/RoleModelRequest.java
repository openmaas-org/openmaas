/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.chat.adapter.web.dto;

import jakarta.validation.constraints.Pattern;

/** 角色模型选择请求。 */
public record RoleModelRequest(
        @Pattern(regexp = "PLATFORM|TENANT_DEFAULT|EXTERNAL") String provider,
        Long modelProfileId) {
}
