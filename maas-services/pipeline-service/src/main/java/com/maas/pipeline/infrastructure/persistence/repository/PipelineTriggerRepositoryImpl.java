/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.pipeline.infrastructure.persistence.repository;

import com.maas.pipeline.domain.entity.PipelineTrigger;
import com.maas.pipeline.domain.repository.PipelineTriggerRepository;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.stereotype.Repository;

import java.sql.PreparedStatement;
import java.sql.Timestamp;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;

/**
 * 流水线触发器仓储实现。
 *
 * <p>分层：infrastructure。</p>
 */
@Repository
public class PipelineTriggerRepositoryImpl implements PipelineTriggerRepository {

    private static final RowMapper<PipelineTrigger> ROW = (rs, n) -> {
        PipelineTrigger t = new PipelineTrigger();
        t.setId(rs.getLong("id"));
        t.setTenantId(rs.getLong("tenant_id"));
        t.setName(rs.getString("name"));
        t.setTriggerType(rs.getString("trigger_type"));
        t.setCronExpr(rs.getString("cron_expr"));
        t.setWebhookToken(rs.getString("webhook_token"));
        t.setPipelineId(rs.getObject("pipeline_id", Long.class));
        t.setConfigJson(rs.getString("config_json"));
        t.setEnabled(rs.getBoolean("enabled"));
        t.setNextRunAt(rs.getObject("next_run_at", OffsetDateTime.class));
        t.setLastRunAt(rs.getObject("last_run_at", OffsetDateTime.class));
        t.setCreatedBy(rs.getObject("created_by", Long.class));
        t.setCreatedAt(rs.getObject("created_at", OffsetDateTime.class));
        t.setUpdatedAt(rs.getObject("updated_at", OffsetDateTime.class));
        return t;
    };

    private final JdbcTemplate jdbc;

    public PipelineTriggerRepositoryImpl(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public PipelineTrigger save(PipelineTrigger t) {
        KeyHolder keys = new GeneratedKeyHolder();
        jdbc.update(con -> {
            PreparedStatement ps = con.prepareStatement("""
                    INSERT INTO pipeline_trigger
                    (tenant_id, name, trigger_type, cron_expr, webhook_token, pipeline_id,
                     config_json, enabled, next_run_at, created_by)
                    VALUES (?, ?, ?, ?, ?, ?, ?::jsonb, ?, ?, ?)
                    """, new String[]{"id"});
            ps.setLong(1, t.getTenantId());
            ps.setString(2, t.getName());
            ps.setString(3, t.getTriggerType());
            ps.setString(4, t.getCronExpr());
            ps.setString(5, t.getWebhookToken());
            ps.setObject(6, t.getPipelineId());
            ps.setString(7, t.getConfigJson());
            ps.setBoolean(8, t.isEnabled());
            ps.setTimestamp(9, t.getNextRunAt() == null ? null : Timestamp.from(t.getNextRunAt().toInstant()));
            ps.setObject(10, t.getCreatedBy());
            return ps;
        }, keys);
        t.setId(keys.getKey() == null ? null : keys.getKey().longValue());
        return t;
    }

    @Override
    public List<PipelineTrigger> list(long tenantId) {
        return jdbc.query("""
                SELECT * FROM pipeline_trigger WHERE tenant_id = ?
                ORDER BY created_at DESC LIMIT 200
                """, ROW, tenantId);
    }

    @Override
    public Optional<PipelineTrigger> find(Long id, long tenantId) {
        return jdbc.query("SELECT * FROM pipeline_trigger WHERE id = ? AND tenant_id = ?",
                ROW, id, tenantId).stream().findFirst();
    }

    @Override
    public Optional<PipelineTrigger> findByToken(String token) {
        return jdbc.query("SELECT * FROM pipeline_trigger WHERE webhook_token = ? AND enabled = true",
                ROW, token).stream().findFirst();
    }

    @Override
    public List<PipelineTrigger> findDue(OffsetDateTime now, int limit) {
        return jdbc.query("""
                SELECT * FROM pipeline_trigger
                WHERE enabled = true AND trigger_type = 'CRON'
                  AND next_run_at IS NOT NULL AND next_run_at <= ?
                ORDER BY next_run_at
                LIMIT ?
                """, ROW, Timestamp.from(now.toInstant()), limit);
    }

    @Override
    public boolean markFired(long id, OffsetDateTime expected, OffsetDateTime next, OffsetDateTime now) {
        return jdbc.update("""
                UPDATE pipeline_trigger
                SET last_run_at = ?, next_run_at = ?, updated_at = ?
                WHERE id = ? AND next_run_at = ?
                """, Timestamp.from(now.toInstant()),
                next == null ? null : Timestamp.from(next.toInstant()),
                Timestamp.from(now.toInstant()), id,
                expected == null ? null : Timestamp.from(expected.toInstant())) == 1;
    }

    @Override
    public void delete(long id, long tenantId) {
        jdbc.update("DELETE FROM pipeline_trigger WHERE id = ? AND tenant_id = ?", id, tenantId);
    }
}
