/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.basemodel.adapter.web.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Size;

/**
 * 取消拉取请求。
 *
 * <p>分层：adapter/web。</p>
 */
@Schema(description = "取消拉取请求")
public record CancelPullRequest(
        @Schema(description = "取消原因", example = "user requested") @Size(max = 256) String reason) {
}
