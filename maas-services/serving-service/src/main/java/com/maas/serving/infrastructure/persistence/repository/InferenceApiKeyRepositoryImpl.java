/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.serving.infrastructure.persistence.repository;

import com.baomidou.mybatisplus.core.toolkit.IdWorker;
import com.maas.serving.domain.entity.InferenceApiKey;
import com.maas.serving.domain.repository.InferenceApiKeyRepository;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;

/**
 * 租户级推理 API Key 仓储实现（JdbcTemplate）。
 *
 * <p>分层：infrastructure。按哈希认证需要跨租户查询，故显式 SQL 并保留租户条件。</p>
 */
@Repository
public class InferenceApiKeyRepositoryImpl implements InferenceApiKeyRepository {

    private final JdbcTemplate jdbc;

    public InferenceApiKeyRepositoryImpl(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public InferenceApiKey save(InferenceApiKey key) {
        if (key.getId() == null) {
            key.setId(IdWorker.getId());
        }
        OffsetDateTime now = OffsetDateTime.now();
        jdbc.update("""
                INSERT INTO inference_api_key
                  (id, tenant_id, name, key_hash, key_prefix, allowed_models_json,
                   expires_at, revoked_at, created_by, created_at, updated_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """, key.getId(), key.getTenantId(), key.getName(), key.getKeyHash(),
                key.getKeyPrefix(), key.getAllowedModelsJson(), key.getExpiresAt(),
                key.getRevokedAt(), key.getCreatedBy(), now, now);
        key.setCreatedAt(now);
        key.setUpdatedAt(now);
        return key;
    }

    @Override
    public void update(InferenceApiKey key) {
        jdbc.update("""
                UPDATE inference_api_key
                SET name=?, key_hash=?, key_prefix=?, allowed_models_json=?,
                    expires_at=?, revoked_at=?, updated_at=now()
                WHERE tenant_id=? AND id=?
                """, key.getName(), key.getKeyHash(), key.getKeyPrefix(),
                key.getAllowedModelsJson(), key.getExpiresAt(), key.getRevokedAt(),
                key.getTenantId(), key.getId());
    }

    @Override
    public Optional<InferenceApiKey> findById(Long tenantId, Long id) {
        return jdbc.query("""
                SELECT * FROM inference_api_key WHERE tenant_id=? AND id=?
                """, mapper(), tenantId, id).stream().findFirst();
    }

    @Override
    public Optional<InferenceApiKey> findByHash(String keyHash) {
        return jdbc.query("""
                SELECT * FROM inference_api_key WHERE key_hash=?
                """, mapper(), keyHash).stream().findFirst();
    }

    @Override
    public List<InferenceApiKey> list(Long tenantId) {
        return jdbc.query("""
                SELECT * FROM inference_api_key WHERE tenant_id=?
                ORDER BY created_at DESC LIMIT 200
                """, mapper(), tenantId);
    }

    private RowMapper<InferenceApiKey> mapper() {
        return (rs, rowNum) -> {
            InferenceApiKey key = new InferenceApiKey();
            key.setId(rs.getLong("id"));
            key.setTenantId(rs.getLong("tenant_id"));
            key.setName(rs.getString("name"));
            key.setKeyHash(rs.getString("key_hash"));
            key.setKeyPrefix(rs.getString("key_prefix"));
            key.setAllowedModelsJson(rs.getString("allowed_models_json"));
            key.setExpiresAt(rs.getObject("expires_at", OffsetDateTime.class));
            key.setRevokedAt(rs.getObject("revoked_at", OffsetDateTime.class));
            key.setCreatedBy(rs.getString("created_by"));
            key.setCreatedAt(rs.getObject("created_at", OffsetDateTime.class));
            key.setUpdatedAt(rs.getObject("updated_at", OffsetDateTime.class));
            return key;
        };
    }
}
