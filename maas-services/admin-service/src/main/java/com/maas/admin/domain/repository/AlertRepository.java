/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.admin.domain.repository;

import com.maas.admin.domain.entity.AlertEvent;

import java.math.BigDecimal;
import java.util.List;

/**
 * 告警仓储端口。
 *
 * <p>分层：domain 定义接口，infrastructure 实现（JdbcTemplate）。</p>
 */
public interface AlertRepository {

    /** 插入告警（同租户/账期/类型/阈值幂等）。 */
    void insertIfAbsent(long tenantId, String period, String type, BigDecimal threshold,
                        BigDecimal actual, String message);

    /** 列出告警。 */
    List<AlertEvent> list(long tenantId, boolean onlyUnacknowledged);

    /** 确认告警。 */
    void acknowledge(Long id);
}
