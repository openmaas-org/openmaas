/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.admin.adapter.web.dto;

import io.swagger.v3.oas.annotations.media.Schema;

/** 系统设置项视图。 */
@Schema(description = "系统设置项")
public record SettingItemResponse(
        @Schema(description = "键") String key,
        @Schema(description = "值（敏感项为掩码）") String value,
        @Schema(description = "是否已配置") boolean hasValue,
        @Schema(description = "是否加密存储") boolean encrypted) {
}
