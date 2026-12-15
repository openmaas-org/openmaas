/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.serving.adapter.web.dto;

import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;

/**
 * 图像生成任务批量删除结果。
 *
 * <p>分层：adapter/web。</p>
 */
@Schema(description = "图像生成任务批量删除结果")
public record ImageGenTaskBatchDeleteResponse(
        @Schema(description = "删除成功数") int deleted,
        @Schema(description = "未删除的任务 ID") List<Long> skipped) {
}
