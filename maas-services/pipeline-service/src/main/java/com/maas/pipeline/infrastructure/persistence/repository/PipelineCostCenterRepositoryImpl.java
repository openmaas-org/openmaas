/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.pipeline.infrastructure.persistence.repository;

import com.maas.common.core.tenant.TenantContext;
import com.maas.pipeline.domain.entity.PipelineBudget;
import com.maas.pipeline.domain.entity.PipelineCostCenter;
import com.maas.pipeline.domain.repository.PipelineCostCenterRepository;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;

/**
 * 成本中心仓储实现。
 *
 * <p>分层：infrastructure。</p>
 */
@Repository
public class PipelineCostCenterRepositoryImpl implements PipelineCostCenterRepository {

    private final JdbcTemplate jdbc;

    public PipelineCostCenterRepositoryImpl(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public List<PipelineCostCenter> listCenters() {
        return jdbc.query("SELECT * FROM pipeline_cost_center WHERE tenant_id=? ORDER BY type, name",
                this::center, TenantContext.getTenantId());
    }

    @Override
    public PipelineCostCenter saveCenter(PipelineCostCenter center) {
        Long id = jdbc.queryForObject("""
                INSERT INTO pipeline_cost_center (tenant_id, parent_id, type, code, name, status)
                VALUES (?, ?, ?, ?, ?, 'ACTIVE') RETURNING id
                """, Long.class, TenantContext.getTenantId(), center.getParentId(), center.getType(),
                center.getCode(), center.getName());
        center.setId(id);
        return center;
    }

    @Override
    public void updateCenter(PipelineCostCenter center) {
        jdbc.update("""
                UPDATE pipeline_cost_center
                SET parent_id=?, type=?, code=?, name=?, status=COALESCE(?, status), updated_at=now()
                WHERE id=? AND tenant_id=?
                """, center.getParentId(), center.getType(), center.getCode(), center.getName(),
                center.getStatus(), center.getId(), TenantContext.getTenantId());
    }

    @Override
    public void deleteCenter(Long id) {
        jdbc.update("DELETE FROM pipeline_cost_center WHERE id=? AND tenant_id=?",
                id, TenantContext.getTenantId());
    }

    @Override
    public Optional<PipelineCostCenter> findCenter(Long id) {
        return jdbc.query("SELECT * FROM pipeline_cost_center WHERE id=? AND tenant_id=?",
                this::center, id, TenantContext.getTenantId()).stream().findFirst();
    }

    @Override
    public int countChildren(Long id) {
        Integer count = jdbc.queryForObject("""
                SELECT count(*) FROM pipeline_cost_center WHERE tenant_id=? AND parent_id=?
                """, Integer.class, TenantContext.getTenantId(), id);
        return count == null ? 0 : count;
    }

    @Override
    public boolean hasBudget(Long id) {
        Integer count = jdbc.queryForObject("""
                SELECT count(*) FROM pipeline_budget WHERE tenant_id=? AND cost_center_id=?
                """, Integer.class, TenantContext.getTenantId(), id);
        return count != null && count > 0;
    }

    @Override
    public boolean hasRunReference(Long id) {
        Integer count = jdbc.queryForObject("""
                SELECT count(*) FROM pipeline_run
                WHERE tenant_id=? AND (project_id=? OR department_id=?)
                """, Integer.class, TenantContext.getTenantId(), String.valueOf(id), String.valueOf(id));
        return count != null && count > 0;
    }

    @Override
    public Optional<PipelineBudget> findBudget(Long costCenterId, String periodMonth) {
        List<PipelineBudget> rows = jdbc.query("""
                SELECT * FROM pipeline_budget
                WHERE tenant_id=? AND period_month=?
                  AND (cost_center_id=? OR (cost_center_id IS NULL AND ? IS NULL))
                ORDER BY cost_center_id NULLS LAST LIMIT 1
                """, this::budget, TenantContext.getTenantId(), periodMonth, costCenterId, costCenterId);
        return rows.stream().findFirst();
    }

    @Override
    public List<PipelineBudget> listBudgets(String periodMonth) {
        return jdbc.query("SELECT * FROM pipeline_budget WHERE tenant_id=? AND period_month=?",
                this::budget, TenantContext.getTenantId(), periodMonth);
    }

    @Override
    public void saveBudget(Long tenantId, Long costCenterId, String periodMonth, BigDecimal amountCny) {
        jdbc.update("""
                INSERT INTO pipeline_budget (tenant_id, cost_center_id, period_month, amount_cny)
                VALUES (?, ?, ?, ?)
                ON CONFLICT (tenant_id, cost_center_id, period_month)
                DO UPDATE SET amount_cny=EXCLUDED.amount_cny, updated_at=now()
                """, tenantId, costCenterId, periodMonth, amountCny);
    }

    private PipelineCostCenter center(ResultSet rs, int row) throws SQLException {
        PipelineCostCenter c = new PipelineCostCenter();
        c.setId(rs.getLong("id"));
        c.setTenantId(rs.getLong("tenant_id"));
        long parent = rs.getLong("parent_id");
        c.setParentId(rs.wasNull() ? null : parent);
        c.setType(rs.getString("type"));
        c.setCode(rs.getString("code"));
        c.setName(rs.getString("name"));
        c.setStatus(rs.getString("status"));
        c.setCreatedAt(rs.getObject("created_at", OffsetDateTime.class));
        c.setUpdatedAt(rs.getObject("updated_at", OffsetDateTime.class));
        return c;
    }

    private PipelineBudget budget(ResultSet rs, int row) throws SQLException {
        PipelineBudget b = new PipelineBudget();
        b.setId(rs.getLong("id"));
        b.setTenantId(rs.getLong("tenant_id"));
        long center = rs.getLong("cost_center_id");
        b.setCostCenterId(rs.wasNull() ? null : center);
        b.setPeriodMonth(rs.getString("period_month"));
        b.setAmountCny(rs.getBigDecimal("amount_cny"));
        b.setCreatedAt(rs.getObject("created_at", OffsetDateTime.class));
        b.setUpdatedAt(rs.getObject("updated_at", OffsetDateTime.class));
        return b;
    }
}
