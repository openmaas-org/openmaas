/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.admin.app.dto;

import java.math.BigDecimal;

/**
 * 默认配额（primitive long，避免 boxed Long 被序列化为字符串）。
 *
 * @param monthlyCostYuan 成本上限（元）
 * @param monthlyTokens    Token 上限
 * @param monthlyGpuHours  GPU 小时上限
 */
public record QuotaDefaults(BigDecimal monthlyCostYuan, long monthlyTokens, long monthlyGpuHours) {
}
