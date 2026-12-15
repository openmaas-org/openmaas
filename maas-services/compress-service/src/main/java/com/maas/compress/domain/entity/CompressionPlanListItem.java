package com.maas.compress.domain.entity;

import java.time.OffsetDateTime;

/** 方案列表只读行。 */
public record CompressionPlanListItem(
        Long id, String name, String status, String templateId,
        Long sourceModelId, Long sourceArtifactId, String sourceName,
        Long createdBy, String createdByName,
        OffsetDateTime archivedAt, Long archivedBy,
        OffsetDateTime createdAt, OffsetDateTime updatedAt) {
}
