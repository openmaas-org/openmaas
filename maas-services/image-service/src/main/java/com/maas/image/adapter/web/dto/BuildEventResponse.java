package com.maas.image.adapter.web.dto;

import io.swagger.v3.oas.annotations.media.Schema;

import java.time.OffsetDateTime;

/** 构建事件响应。 */
@Schema(description = "构建事件")
public record BuildEventResponse(Long id, Long buildId, String type, String payload, OffsetDateTime createdAt,
                                 String fromState, String toState, String event, String operator,
                                 Long sequenceNumber) {
}
