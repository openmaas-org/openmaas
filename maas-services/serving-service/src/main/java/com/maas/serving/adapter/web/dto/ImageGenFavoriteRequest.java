/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.serving.adapter.web.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;

/**
 * 图像生成任务收藏标记请求。
 *
 * <p>分层：adapter/web。</p>
 */
@Schema(description = "图像生成任务收藏标记")
public record ImageGenFavoriteRequest(
        @NotNull @Schema(description = "是否收藏") Boolean favorite) {
}
