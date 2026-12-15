/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.serving.adapter.web.dto;

import com.maas.serving.domain.entity.InferenceRouteEvent;
import io.swagger.v3.oas.annotations.media.Schema;

import java.time.OffsetDateTime;

/**
 * 推理路由事件响应。
 *
 * <p>分层：adapter/web。</p>
 */
@Schema(description = "推理路由事件")
public record InferenceRouteEventResponse(
        @Schema(description = "事件 ID") Long id,
        @Schema(description = "路由 ID") Long routeId,
        @Schema(description = "事件类型") String eventType,
        @Schema(description = "变更前权重") Integer fromWeight,
        @Schema(description = "变更后权重") Integer toWeight,
        @Schema(description = "变更前状态") String fromStatus,
        @Schema(description = "变更后状态") String toStatus,
        @Schema(description = "原因") String reason,
        @Schema(description = "指标快照 JSON") String metricsJson,
        @Schema(description = "操作人") String operator,
        @Schema(description = "创建时间") OffsetDateTime createdAt) {

    /** 从领域对象转换。 */
    public static InferenceRouteEventResponse from(InferenceRouteEvent event) {
        return new InferenceRouteEventResponse(event.getId(), event.getRouteId(),
                event.getEventType(), event.getFromWeight(), event.getToWeight(),
                event.getFromStatus(), event.getToStatus(), event.getReason(),
                event.getMetricsJson(), event.getOperator(), event.getCreatedAt());
    }
}
