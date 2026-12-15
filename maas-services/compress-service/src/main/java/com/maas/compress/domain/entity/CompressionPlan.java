/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.compress.domain.entity;

import java.time.OffsetDateTime;

/**
 * 压缩方案定义。
 *
 * <p>分层：domain。单任务/线性方案/DAG 共用；首期只创建单节点 plan。</p>
 */
public record CompressionPlan(
        Long id,
        Long tenantId,
        String name,
        String status,
        String templateId,
        String profileRef,
        String profileSnapshot,
        String profileHash,
        String inputsJson,
        String planHash,
        Integer revision,
        Long createdBy,
        OffsetDateTime createdAt,
        OffsetDateTime updatedAt) {
}
