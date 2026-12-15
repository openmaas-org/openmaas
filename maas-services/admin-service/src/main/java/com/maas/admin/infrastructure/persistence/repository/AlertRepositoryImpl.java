/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.admin.infrastructure.persistence.repository;

import com.maas.admin.domain.entity.AlertEvent;
import com.maas.admin.domain.repository.AlertRepository;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;

/**
 * 告警仓储实现（JdbcTemplate）。
 *
 * <p>分层：infrastructure。</p>
 */
@Repository
public class AlertRepositoryImpl implements AlertRepository {

    private final JdbcTemplate jdbc;

    public AlertRepositoryImpl(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void insertIfAbsent(long tenantId, String period, String type, BigDecimal threshold,
                               BigDecimal actual, String message) {
        jdbc.update("INSERT INTO alert_event (id, tenant_id, period, type, threshold, actual,"
                        + " message, acknowledged, created_at)"
                        + " VALUES ((extract(epoch from now())*1000000)::bigint, ?, ?, ?, ?, ?, ?, false, now())"
                        + " ON CONFLICT (tenant_id, period, type, threshold) DO NOTHING",
                tenantId, period, type, threshold, actual, message);
    }

    @Override
    public List<AlertEvent> list(long tenantId, boolean onlyUnacknowledged) {
        String sql = "SELECT id, tenant_id, period, type, threshold, actual, message, acknowledged,"
                + " created_at FROM alert_event WHERE tenant_id=?"
                + (onlyUnacknowledged ? " AND acknowledged=false" : "")
                + " ORDER BY created_at DESC";
        return jdbc.query(sql, (rs, i) -> {
            AlertEvent alert = new AlertEvent();
            alert.setId(rs.getLong("id"));
            alert.setTenantId(rs.getLong("tenant_id"));
            alert.setPeriod(rs.getString("period"));
            alert.setType(rs.getString("type"));
            alert.setThreshold(rs.getBigDecimal("threshold"));
            alert.setActual(rs.getBigDecimal("actual"));
            alert.setMessage(rs.getString("message"));
            alert.setAcknowledged(rs.getBoolean("acknowledged"));
            alert.setCreatedAt(rs.getObject("created_at", OffsetDateTime.class));
            return alert;
        }, tenantId);
    }

    @Override
    public void acknowledge(Long id) {
        jdbc.update("UPDATE alert_event SET acknowledged=true WHERE id=?", id);
    }
}
