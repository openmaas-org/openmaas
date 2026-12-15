/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.admin.infrastructure.persistence.repository;

import com.maas.admin.domain.entity.UsageDaily;
import com.maas.admin.domain.repository.UsageRepository;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 用量仓储实现（JdbcTemplate）。
 *
 * <p>分层：infrastructure。</p>
 */
@Repository
public class UsageRepositoryImpl implements UsageRepository {

    private final JdbcTemplate jdbc;

    public UsageRepositoryImpl(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void upsert(long tenantId, LocalDate date, String metric, BigDecimal quantity,
                       BigDecimal costYuan) {
        jdbc.update("INSERT INTO usage_daily (id, tenant_id, usage_date, metric, quantity,"
                        + " cost_yuan, created_at, updated_at)"
                        + " VALUES ((extract(epoch from now())*1000000)::bigint, ?, ?, ?, ?, ?, now(), now())"
                        + " ON CONFLICT (tenant_id, usage_date, metric) DO UPDATE SET"
                        + " quantity=EXCLUDED.quantity, cost_yuan=EXCLUDED.cost_yuan, updated_at=now()",
                tenantId, date, metric, quantity, costYuan);
    }

    @Override
    public List<UsageDaily> listRange(long tenantId, LocalDate from, LocalDate to) {
        return jdbc.query("SELECT usage_date, metric, quantity, cost_yuan FROM usage_daily"
                        + " WHERE tenant_id=? AND usage_date>=? AND usage_date<=?"
                        + " ORDER BY usage_date, metric",
                (rs, i) -> {
                    UsageDaily usage = new UsageDaily();
                    usage.setTenantId(tenantId);
                    usage.setUsageDate(rs.getObject("usage_date", LocalDate.class));
                    usage.setMetric(rs.getString("metric"));
                    usage.setQuantity(rs.getBigDecimal("quantity"));
                    usage.setCostYuan(rs.getBigDecimal("cost_yuan"));
                    return usage;
                }, tenantId, from, to);
    }

    @Override
    public Map<String, BigDecimal[]> monthTotals(long tenantId, LocalDate monthStart) {
        Map<String, BigDecimal[]> totals = new HashMap<>();
        jdbc.query("SELECT metric, sum(quantity) AS q, sum(cost_yuan) AS c FROM usage_daily"
                        + " WHERE tenant_id=? AND usage_date>=?"
                        + " GROUP BY metric",
                rs -> {
                    totals.put(rs.getString("metric"), new BigDecimal[]{
                            rs.getBigDecimal("q"), rs.getBigDecimal("c")});
                }, tenantId, monthStart);
        return totals;
    }
}
