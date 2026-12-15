/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.serving.infrastructure.persistence.repository;

import com.baomidou.mybatisplus.core.toolkit.IdWorker;
import com.maas.serving.domain.entity.InferenceRouteEvent;
import com.maas.serving.domain.repository.InferenceRouteEventRepository;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.time.OffsetDateTime;
import java.util.List;

/**
 * 推理路由事件仓储实现（JdbcTemplate）。
 *
 * <p>分层：infrastructure。</p>
 */
@Repository
public class InferenceRouteEventRepositoryImpl implements InferenceRouteEventRepository {

    private final JdbcTemplate jdbc;

    public InferenceRouteEventRepositoryImpl(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public InferenceRouteEvent save(InferenceRouteEvent event) {
        if (event.getId() == null) {
            event.setId(IdWorker.getId());
        }
        OffsetDateTime now = OffsetDateTime.now();
        jdbc.update("""
                INSERT INTO inference_route_event
                  (id, tenant_id, route_id, event_type, from_weight, to_weight,
                   from_status, to_status, reason, metrics_json, operator, created_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """, event.getId(), event.getTenantId(), event.getRouteId(), event.getEventType(),
                event.getFromWeight(), event.getToWeight(), event.getFromStatus(), event.getToStatus(),
                event.getReason(), event.getMetricsJson(), event.getOperator(), now);
        event.setCreatedAt(now);
        return event;
    }

    @Override
    public List<InferenceRouteEvent> list(Long tenantId, Long routeId, int limit) {
        return jdbc.query("""
                SELECT * FROM inference_route_event
                WHERE tenant_id=? AND route_id=?
                ORDER BY created_at DESC LIMIT ?
                """, mapper(), tenantId, routeId, Math.max(1, Math.min(500, limit)));
    }

    private RowMapper<InferenceRouteEvent> mapper() {
        return (rs, rowNum) -> {
            InferenceRouteEvent event = new InferenceRouteEvent();
            event.setId(rs.getLong("id"));
            event.setTenantId(rs.getLong("tenant_id"));
            event.setRouteId(rs.getLong("route_id"));
            event.setEventType(rs.getString("event_type"));
            event.setFromWeight(rs.getObject("from_weight", Integer.class));
            event.setToWeight(rs.getObject("to_weight", Integer.class));
            event.setFromStatus(rs.getString("from_status"));
            event.setToStatus(rs.getString("to_status"));
            event.setReason(rs.getString("reason"));
            event.setMetricsJson(rs.getString("metrics_json"));
            event.setOperator(rs.getString("operator"));
            event.setCreatedAt(rs.getObject("created_at", OffsetDateTime.class));
            return event;
        };
    }
}
