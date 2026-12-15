package com.maas.compress.adapter.web.dto;

import java.time.OffsetDateTime;

/** 方案列表行。 */
public record CompressionPlanListItemResponse(
        Long id, String name, String status, String templateId,
        Long sourceModelId, Long sourceArtifactId, String sourceName,
        Long createdBy, String createdByName, OffsetDateTime archivedAt, Long archivedBy,
        OffsetDateTime createdAt, OffsetDateTime updatedAt) {
}
