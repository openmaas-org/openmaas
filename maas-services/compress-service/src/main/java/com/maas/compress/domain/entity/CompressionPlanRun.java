/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.compress.domain.entity;

import java.time.OffsetDateTime;

/** 压缩方案执行实例。 */
public record CompressionPlanRun(
        Long id,
        Long tenantId,
        Long planId,
        String status,
        String profileHash,
        Long triggeredBy,
        OffsetDateTime startedAt,
        OffsetDateTime finishedAt,
        String errorMessage,
        OffsetDateTime createdAt) {
}
