package com.maas.artifact.app.dto;

import java.time.OffsetDateTime;

/** 制品清理模型。 */
public final class ArtifactCleanupModels {

    private ArtifactCleanupModels() {
    }

    /** 清理任务。 */
    public record Job(Long id, Long tenantId, Long artifactId, String status, String reason,
                      String requestedBy, OffsetDateTime requestedAt,
                      OffsetDateTime purgeAfter, OffsetDateTime purgedAt,
                      Long sizeBytes, String errorMessage) {
    }

    /** 清理请求结果。 */
    public record RequestResult(Job job, String message) {
    }
}
