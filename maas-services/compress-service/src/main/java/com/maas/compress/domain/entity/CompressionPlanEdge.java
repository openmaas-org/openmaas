/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.compress.domain.entity;

import java.time.OffsetDateTime;

/** 压缩方案步骤依赖。 */
public record CompressionPlanEdge(Long id, Long tenantId, Long planId, Long fromStepId,
                                  Long toStepId, String condition, OffsetDateTime createdAt) {
}
