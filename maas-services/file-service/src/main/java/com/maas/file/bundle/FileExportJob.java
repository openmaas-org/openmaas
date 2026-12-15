package com.maas.file.bundle;

import java.time.OffsetDateTime;

/** 大文件导出任务。 */
public record FileExportJob(
        Long id, Long tenantId, String userId, String domain, Long sourceId,
        String status, String message, String bucket, String objectKey,
        Long sizeBytes, Integer fileCount, OffsetDateTime createdAt,
        OffsetDateTime startedAt, OffsetDateTime finishedAt, OffsetDateTime expiresAt) {
}
