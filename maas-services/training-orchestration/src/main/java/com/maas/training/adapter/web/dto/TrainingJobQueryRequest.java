/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.training.adapter.web.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;

import java.util.List;

/**
 * 训练任务分页查询请求。
 *
 * <p>分层：adapter/web。</p>
 */
@Schema(description = "训练任务分页查询条件")
public record TrainingJobQueryRequest(
        @Schema(description = "页码，从 1 开始", defaultValue = "1") @Min(1) Integer page,
        @Schema(description = "每页条数", defaultValue = "20") @Min(1) @Max(200) Integer size,
        @Schema(description = "任务名关键字（模糊）") String keyword,
        @Schema(description = "训练方法: lora/qlora/full/dpo/pretrain") String method,
        @Schema(description = "状态: pending/queued/running/succeeded/failed/cancelled") String status,
        @Schema(description = "状态集合（分组筛选，逗号分隔），与 status 二选一") List<String> statuses) {
}
