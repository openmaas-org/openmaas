package com.maas.compress.adapter.web.dto;

import com.fasterxml.jackson.databind.JsonNode;

import java.time.OffsetDateTime;

/** 方案模板响应。 */
public record CompressionPlanTemplateResponse(
        Long id, Long tenantId, String scope, String code, String name, String description,
        String status, Integer version, JsonNode definition, JsonNode inputSchema,
        OffsetDateTime createdAt, OffsetDateTime updatedAt, OffsetDateTime publishedAt,
        Long usageCount) {
}
