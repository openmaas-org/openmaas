/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.image.domain.vo;

import java.time.OffsetDateTime;

/**
 * 镜像扫描结果（SBOM/漏洞，按主体最新一份）。
 *
 * @param id             主键
 * @param tenantId       租户
 * @param subjectType    主体类型（base/artifact）
 * @param subjectId      主体 ID
 * @param scanner        扫描器
 * @param scannerVersion 扫描器版本
 * @param sbomJson       SBOM（CycloneDX JSON）
 * @param scanJson       漏洞明细（Trivy JSON）
 * @param status         策略结果（scanned/flagged）
 * @param scannedAt      扫描时间
 * @param createdAt      创建时间
 * @param updatedAt      更新时间
 */
public record ScannerResult(Long id, Long tenantId, String subjectType, Long subjectId, String scanner,
                        String scannerVersion, String sbomJson, String scanJson, String status,
                        OffsetDateTime scannedAt, OffsetDateTime createdAt, OffsetDateTime updatedAt) {
}
