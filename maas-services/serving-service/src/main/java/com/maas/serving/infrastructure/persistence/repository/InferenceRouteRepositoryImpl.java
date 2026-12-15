/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.serving.infrastructure.persistence.repository;

import com.baomidou.mybatisplus.core.toolkit.IdWorker;
import com.maas.serving.domain.entity.InferenceRoute;
import com.maas.serving.domain.repository.InferenceRouteRepository;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;

/**
 * 推理路由仓储实现（JdbcTemplate）。
 *
 * <p>分层：infrastructure。</p>
 */
@Repository
public class InferenceRouteRepositoryImpl implements InferenceRouteRepository {

    private final JdbcTemplate jdbc;

    public InferenceRouteRepositoryImpl(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public InferenceRoute save(InferenceRoute route) {
        if (route.getId() == null) {
            route.setId(IdWorker.getId());
        }
        OffsetDateTime now = OffsetDateTime.now();
        jdbc.update("""
                INSERT INTO inference_route
                  (id, tenant_id, name, stable_endpoint_id, canary_endpoint_id,
                   canary_weight, sticky_key, status, gate_policy_json, created_by,
                   approved_by, created_at, updated_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """, route.getId(), route.getTenantId(), route.getName(),
                route.getStableEndpointId(), route.getCanaryEndpointId(),
                route.getCanaryWeight(), route.getStickyKey(), route.getStatus(),
                route.getGatePolicyJson(), route.getCreatedBy(), route.getApprovedBy(),
                now, now);
        route.setCreatedAt(now);
        route.setUpdatedAt(now);
        return route;
    }

    @Override
    public InferenceRoute update(InferenceRoute route) {
        jdbc.update("""
                UPDATE inference_route
                SET canary_weight=?, status=?, gate_policy_json=?, approved_by=?,
                    updated_at=now()
                WHERE tenant_id=? AND id=?
                """, route.getCanaryWeight(), route.getStatus(), route.getGatePolicyJson(),
                route.getApprovedBy(), route.getTenantId(), route.getId());
        return route;
    }

    @Override
    public Optional<InferenceRoute> findById(Long tenantId, Long id) {
        List<InferenceRoute> rows = jdbc.query("""
                SELECT * FROM inference_route WHERE tenant_id=? AND id=?
                """, mapper(), tenantId, id);
        return rows.stream().findFirst();
    }

    @Override
    public List<InferenceRoute> list(Long tenantId) {
        return jdbc.query("""
                SELECT * FROM inference_route WHERE tenant_id=?
                ORDER BY created_at DESC LIMIT 200
                """, mapper(), tenantId);
    }

    @Override
    public List<InferenceRoute> listActiveForRollback() {
        return jdbc.query("""
                SELECT * FROM inference_route
                WHERE canary_weight > 0 AND status IN ('canary', 'production')
                ORDER BY updated_at ASC LIMIT 500
                """, mapper());
    }

    private RowMapper<InferenceRoute> mapper() {
        return (rs, rowNum) -> {
            InferenceRoute route = new InferenceRoute();
            route.setId(rs.getLong("id"));
            route.setTenantId(rs.getLong("tenant_id"));
            route.setName(rs.getString("name"));
            route.setStableEndpointId(rs.getLong("stable_endpoint_id"));
            route.setCanaryEndpointId(rs.getLong("canary_endpoint_id"));
            route.setCanaryWeight(rs.getInt("canary_weight"));
            route.setStickyKey(rs.getString("sticky_key"));
            route.setStatus(rs.getString("status"));
            route.setGatePolicyJson(rs.getString("gate_policy_json"));
            route.setCreatedBy(rs.getString("created_by"));
            route.setApprovedBy(rs.getString("approved_by"));
            route.setCreatedAt(rs.getObject("created_at", OffsetDateTime.class));
            route.setUpdatedAt(rs.getObject("updated_at", OffsetDateTime.class));
            return route;
        };
    }
}
