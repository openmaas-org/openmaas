/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.serving.adapter.web.dto;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * 路由解析请求。
 *
 * @param sessionId 会话 ID；用于会话级 sticky
 */
public record InferenceRouteResolveRequest(
        @Schema(description = "会话 ID，用于会话级 sticky") String sessionId) {
}
