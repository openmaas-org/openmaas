package com.maas.compress.domain.entity;

import java.time.OffsetDateTime;

/** 方案创建幂等记录。 */
public record CompressionPlanIdempotency(
        Long id, Long tenantId, String userId, String idemKey, String requestHash,
        Long planId, OffsetDateTime createdAt, OffsetDateTime expiresAt) {
}
