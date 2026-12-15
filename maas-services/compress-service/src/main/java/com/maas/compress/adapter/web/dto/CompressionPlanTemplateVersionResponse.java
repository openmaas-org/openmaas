package com.maas.compress.adapter.web.dto;

import com.fasterxml.jackson.databind.JsonNode;

import java.time.OffsetDateTime;

/** 模板历史版本。 */
public record CompressionPlanTemplateVersionResponse(
        Long id, Integer version, JsonNode definition, JsonNode inputSchema,
        Long createdBy, OffsetDateTime createdAt, OffsetDateTime publishedAt, Long publishedBy) {
}
