package com.maas.compress.domain.entity;

import java.time.OffsetDateTime;

/** 压缩方案模板。 */
public record CompressionPlanTemplate(
        Long id, Long tenantId, String scope, String code, String name, String description,
        String status, Integer currentVersion, Long createdBy,
        OffsetDateTime createdAt, OffsetDateTime updatedAt,
        OffsetDateTime publishedAt, OffsetDateTime archivedAt) {
}
