/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.serving.infrastructure.persistence.repository;

import com.baomidou.mybatisplus.core.toolkit.IdWorker;
import com.maas.serving.domain.entity.InferenceModelAlias;
import com.maas.serving.domain.repository.InferenceModelAliasRepository;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;

/**
 * 逻辑模型别名仓储实现（JdbcTemplate）。
 *
 * <p>分层：infrastructure。所有查询显式带 tenant_id。</p>
 */
@Repository
public class InferenceModelAliasRepositoryImpl implements InferenceModelAliasRepository {

    private final JdbcTemplate jdbc;

    public InferenceModelAliasRepositoryImpl(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public InferenceModelAlias save(InferenceModelAlias alias) {
        if (alias.getId() == null) {
            alias.setId(IdWorker.getId());
        }
        OffsetDateTime now = OffsetDateTime.now();
        jdbc.update("""
                INSERT INTO inference_model_alias
                  (id, tenant_id, alias, target_type, target_id, description, enabled,
                   created_by, created_at, updated_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """, alias.getId(), alias.getTenantId(), alias.getAlias(),
                alias.getTargetType(), alias.getTargetId(), alias.getDescription(),
                alias.isEnabled(), alias.getCreatedBy(), now, now);
        alias.setCreatedAt(now);
        alias.setUpdatedAt(now);
        return alias;
    }

    @Override
    public void update(InferenceModelAlias alias) {
        jdbc.update("""
                UPDATE inference_model_alias
                SET target_type=?, target_id=?, description=?, enabled=?, updated_at=now()
                WHERE tenant_id=? AND id=?
                """, alias.getTargetType(), alias.getTargetId(), alias.getDescription(),
                alias.isEnabled(), alias.getTenantId(), alias.getId());
    }

    @Override
    public Optional<InferenceModelAlias> findById(Long tenantId, Long id) {
        return jdbc.query("""
                SELECT * FROM inference_model_alias WHERE tenant_id=? AND id=?
                """, mapper(), tenantId, id).stream().findFirst();
    }

    @Override
    public Optional<InferenceModelAlias> findByAlias(Long tenantId, String alias) {
        return jdbc.query("""
                SELECT * FROM inference_model_alias WHERE tenant_id=? AND alias=?
                """, mapper(), tenantId, alias).stream().findFirst();
    }

    @Override
    public List<InferenceModelAlias> list(Long tenantId) {
        return jdbc.query("""
                SELECT * FROM inference_model_alias WHERE tenant_id=?
                ORDER BY alias ASC LIMIT 500
                """, mapper(), tenantId);
    }

    @Override
    public void delete(Long tenantId, Long id) {
        jdbc.update("""
                DELETE FROM inference_model_alias WHERE tenant_id=? AND id=?
                """, tenantId, id);
    }

    private RowMapper<InferenceModelAlias> mapper() {
        return (rs, rowNum) -> {
            InferenceModelAlias alias = new InferenceModelAlias();
            alias.setId(rs.getLong("id"));
            alias.setTenantId(rs.getLong("tenant_id"));
            alias.setAlias(rs.getString("alias"));
            alias.setTargetType(rs.getString("target_type"));
            alias.setTargetId(rs.getLong("target_id"));
            alias.setDescription(rs.getString("description"));
            alias.setEnabled(rs.getBoolean("enabled"));
            alias.setCreatedBy(rs.getString("created_by"));
            alias.setCreatedAt(rs.getObject("created_at", OffsetDateTime.class));
            alias.setUpdatedAt(rs.getObject("updated_at", OffsetDateTime.class));
            return alias;
        };
    }
}
