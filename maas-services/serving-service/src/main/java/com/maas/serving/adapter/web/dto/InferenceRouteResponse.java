/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.serving.adapter.web.dto;

import com.maas.serving.domain.entity.InferenceRoute;
import io.swagger.v3.oas.annotations.media.Schema;

import java.time.OffsetDateTime;

/**
 * 推理路由响应。
 */
@Schema(description = "推理路由响应")
public record InferenceRouteResponse(
        @Schema(description = "路由 ID") Long id,
        @Schema(description = "路由名") String name,
        @Schema(description = "稳定端点 ID") Long stableEndpointId,
        @Schema(description = "灰度端点 ID") Long canaryEndpointId,
        @Schema(description = "灰度权重 0-100") Integer canaryWeight,
        @Schema(description = "粘性键") String stickyKey,
        @Schema(description = "状态") String status,
        @Schema(description = "门禁策略 JSON") String gatePolicyJson,
        @Schema(description = "创建人") String createdBy,
        @Schema(description = "审批人") String approvedBy,
        @Schema(description = "创建时间") OffsetDateTime createdAt,
        @Schema(description = "更新时间") OffsetDateTime updatedAt) {

    /** 从领域对象转换。 */
    public static InferenceRouteResponse from(InferenceRoute route) {
        return new InferenceRouteResponse(route.getId(), route.getName(),
                route.getStableEndpointId(), route.getCanaryEndpointId(),
                route.getCanaryWeight(), route.getStickyKey(), route.getStatus(),
                route.getGatePolicyJson(), route.getCreatedBy(), route.getApprovedBy(),
                route.getCreatedAt(), route.getUpdatedAt());
    }
}
