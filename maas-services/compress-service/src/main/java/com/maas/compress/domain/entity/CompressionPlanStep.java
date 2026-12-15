/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.compress.domain.entity;

import java.time.OffsetDateTime;

/** 压缩方案原子步骤。 */
public record CompressionPlanStep(
        Long id,
        Long tenantId,
        Long planId,
        String stepKey,
        String stepType,
        String subtype,
        String displayName,
        String paramsJson,
        String inputsJson,
        String outputsSchema,
        OffsetDateTime createdAt) {
}
