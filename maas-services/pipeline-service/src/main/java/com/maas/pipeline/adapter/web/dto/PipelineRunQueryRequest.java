/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.pipeline.adapter.web.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;

/**
 * 流水线运行分页查询。
 *
 * <p>分层：adapter/web。</p>
 *
 * @param page 页码
 * @param size 每页条数
 * @param keyword 关键字
 * @param status 状态
 * @param pathType 路径类型
 * @param createdFrom 创建时间起（ISO-8601）
 * @param createdTo 创建时间止（ISO-8601）
 */
@Schema(description = "流水线运行分页查询")
public record PipelineRunQueryRequest(
        @Schema(description = "页码，从 1 开始", defaultValue = "1") @Min(1) Integer page,
        @Schema(description = "每页条数", defaultValue = "20") @Min(1) @Max(200) Integer size,
        @Schema(description = "名称/运行 ID 关键字") String keyword,
        @Schema(description = "状态") String status,
        @Schema(description = "路径类型") String pathType,
        @Schema(description = "创建时间起") String createdFrom,
        @Schema(description = "创建时间止") String createdTo,
        @Schema(description = "创建人用户 ID") Long createdBy) {
}
