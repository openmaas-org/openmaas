/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.serving.adapter.web.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;

import java.util.List;

/**
 * 图像生成任务批量删除请求。
 *
 * <p>分层：adapter/web。</p>
 */
@Schema(description = "图像生成任务批量删除请求")
public record ImageGenTaskBatchDeleteRequest(
        @Schema(description = "任务 ID 列表") @NotEmpty @Size(max = 100) List<Long> ids) {
}
