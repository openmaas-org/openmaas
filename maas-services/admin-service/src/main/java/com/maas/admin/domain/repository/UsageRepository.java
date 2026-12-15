/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.admin.domain.repository;

import com.maas.admin.domain.entity.UsageDaily;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/**
 * 用量仓储端口。
 *
 * <p>分层：domain 定义接口，infrastructure 实现（JdbcTemplate）。</p>
 */
public interface UsageRepository {

    /** 新增或覆盖某日指标。 */
    void upsert(long tenantId, LocalDate date, String metric, BigDecimal quantity,
                BigDecimal costYuan);

    /** 时间段用量。 */
    List<UsageDaily> listRange(long tenantId, LocalDate from, LocalDate to);

    /** 某月各指标合计（metric → [quantity, costYuan]）。 */
    Map<String, BigDecimal[]> monthTotals(long tenantId, LocalDate monthStart);
}
