/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.image.domain.vo;

import java.time.OffsetDateTime;
import java.util.List;

/**
 * 镜像安全扫描汇总。
 *
 * @param status          策略结果（scanned/flagged）
 * @param scannedAt       扫描时间
 * @param vulnerabilities 漏洞列表
 */
public record ImageSecurity(String status, OffsetDateTime scannedAt, List<ImageVulnerability> vulnerabilities) {
}
