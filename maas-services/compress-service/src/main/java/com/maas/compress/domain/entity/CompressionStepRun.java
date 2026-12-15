/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.compress.domain.entity;

import java.time.OffsetDateTime;

/** 压缩方案单步执行。 */
public record CompressionStepRun(
        Long id,
        Long tenantId,
        Long runId,
        Long stepId,
        String status,
        Integer attempt,
        Integer progress,
        Long jobId,
        String outputsJson,
        String metricsJson,
        String errorMessage,
        OffsetDateTime startedAt,
        OffsetDateTime finishedAt,
        OffsetDateTime createdAt) {
}
