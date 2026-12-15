/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.pipeline.infrastructure.persistence.repository;

import com.maas.common.core.tenant.TenantContext;
import com.maas.pipeline.domain.entity.PipelineApprovalRule;
import com.maas.pipeline.domain.repository.PipelineApprovalRepository;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Optional;

/** 审批仓储实现。 */
@Repository
public class PipelineApprovalRepositoryImpl implements PipelineApprovalRepository {

    private final JdbcTemplate jdbc;

    public PipelineApprovalRepositoryImpl(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public List<PipelineApprovalRule> listRules() {
        return jdbc.query("SELECT * FROM pipeline_approval_rule WHERE tenant_id=? ORDER BY priority DESC, id",
                this::rule, TenantContext.getTenantId());
    }

    @Override
    public PipelineApprovalRule saveRule(PipelineApprovalRule rule) {
        Long id = jdbc.queryForObject("""
                INSERT INTO pipeline_approval_rule
                (tenant_id, name, path_type, min_estimated_cny, required_approvals, priority, enabled, levels_json)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?) RETURNING id
                """, Long.class, TenantContext.getTenantId(), rule.getName(), rule.getPathType(),
                rule.getMinEstimatedCny(), rule.getRequiredApprovals(), rule.getPriority(), rule.isEnabled(),
                rule.getLevelsJson());
        rule.setId(id);
        return rule;
    }

    @Override
    public void updateRule(PipelineApprovalRule rule) {
        jdbc.update("""
                UPDATE pipeline_approval_rule SET name=?, path_type=?, min_estimated_cny=?,
                required_approvals=?, priority=?, enabled=?, levels_json=?, updated_at=now()
                WHERE id=? AND tenant_id=?
                """, rule.getName(), rule.getPathType(), rule.getMinEstimatedCny(), rule.getRequiredApprovals(),
                rule.getPriority(), rule.isEnabled(), rule.getLevelsJson(), rule.getId(), TenantContext.getTenantId());
    }

    @Override
    public void deleteRule(Long id) {
        jdbc.update("DELETE FROM pipeline_approval_rule WHERE id=? AND tenant_id=?",
                id, TenantContext.getTenantId());
    }

    @Override
    public Optional<PipelineApprovalRule> match(String pathType, BigDecimal estimatedCny) {
        return jdbc.query("""
                SELECT * FROM pipeline_approval_rule
                WHERE tenant_id=? AND enabled=true
                  AND (path_type IS NULL OR path_type=?)
                  AND min_estimated_cny <= ?
                ORDER BY priority DESC, id LIMIT 1
                """, this::rule, TenantContext.getTenantId(), pathType,
                estimatedCny == null ? BigDecimal.ZERO : estimatedCny).stream().findFirst();
    }

    @Override
    public int approve(String runId, Integer level, Long approverId, String decision, String note) {
        return jdbc.update("""
                INSERT INTO pipeline_run_approval (tenant_id, run_id, level_order, approver_id, decision, note)
                VALUES (?, ?, ?, ?, ?, ?)
                ON CONFLICT (run_id, approver_id, level_order)
                DO UPDATE SET decision=EXCLUDED.decision, note=EXCLUDED.note
                """, TenantContext.getTenantId(), runId, level == null ? 1 : level, approverId, decision, note);
    }

    @Override
    public int countApproved(String runId, Integer level) {
        Integer count = jdbc.queryForObject("""
                SELECT count(DISTINCT approver_id) FROM pipeline_run_approval
                WHERE tenant_id=? AND run_id=? AND level_order=? AND decision='APPROVED'
                """, Integer.class, TenantContext.getTenantId(), runId, level == null ? 1 : level);
        return count == null ? 0 : count;
    }

    @Override
    public boolean hasDecision(String runId, Integer level, Long approverId) {
        Integer count = jdbc.queryForObject("""
                SELECT count(*) FROM pipeline_run_approval
                WHERE tenant_id=? AND run_id=? AND level_order=? AND approver_id=?
                """, Integer.class, TenantContext.getTenantId(), runId, level == null ? 1 : level, approverId);
        return count != null && count > 0;
    }

    private PipelineApprovalRule rule(ResultSet rs, int row) throws SQLException {
        PipelineApprovalRule rule = new PipelineApprovalRule();
        rule.setId(rs.getLong("id"));
        rule.setTenantId(rs.getLong("tenant_id"));
        rule.setName(rs.getString("name"));
        rule.setPathType(rs.getString("path_type"));
        rule.setMinEstimatedCny(rs.getBigDecimal("min_estimated_cny"));
        rule.setRequiredApprovals(rs.getInt("required_approvals"));
        rule.setPriority(rs.getInt("priority"));
        rule.setEnabled(rs.getBoolean("enabled"));
        rule.setLevelsJson(rs.getString("levels_json"));
        return rule;
    }
}
