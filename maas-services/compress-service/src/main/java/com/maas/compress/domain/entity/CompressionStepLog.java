package com.maas.compress.domain.entity;

import java.time.OffsetDateTime;

/** 压缩步骤日志（已脱敏）。 */
public record CompressionStepLog(
        Long id, Long tenantId, Long planId, Long runId, Long stepRunId,
        Long seq, String level, String message, OffsetDateTime createdAt) {
}
