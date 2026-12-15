/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.training.adapter.web.dto;

import io.swagger.v3.oas.annotations.media.Schema;

/** 节点离线通知请求（内部，node-service 调用）。分层：adapter/web。 */
@Schema(description = "节点离线通知")
public record NodeOfflineRequest(
        @Schema(description = "离线节点 ID") String nodeId) {
}
