/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.image.adapter.web.dto;

import com.maas.image.domain.vo.ImageVulnerability;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

/**
 * 基础镜像安全扫描结果。
 *
 * @param status          策略结果（scanned/flagged）
 * @param scannedAt       扫描时间
 * @param componentCount  构件数量
 * @param severityCounts  各严重级数量（CRITICAL/HIGH/MEDIUM/LOW）
 * @param vulnerabilities 漏洞明细
 */
public record BaseImageSecurityResponse(String status, OffsetDateTime scannedAt, long componentCount,
                                        Map<String, Integer> severityCounts,
                                        List<ImageVulnerability> vulnerabilities) {
}
