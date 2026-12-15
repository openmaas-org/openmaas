/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.basemodel.adapter.web.dto;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * 文件预签名直链响应。
 *
 * @param name             文件名
 * @param url              预签名 GET URL（浏览器直读）
 * @param expiresInSeconds 有效秒数
 */
@Schema(description = "文件预签名直链")
public record FileUrlResponse(
        @Schema(description = "文件名") String name,
        @Schema(description = "预签名 URL") String url,
        @Schema(description = "有效秒数") long expiresInSeconds) {
}
