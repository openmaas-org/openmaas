/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.serving.infrastructure.persistence.repository;

import com.baomidou.mybatisplus.core.toolkit.IdWorker;
import com.maas.serving.domain.entity.InferenceRouteQualitySample;
import com.maas.serving.domain.repository.InferenceRouteQualitySampleRepository;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.time.OffsetDateTime;

/**
 * 推理路由 judge 抽样仓储实现（JdbcTemplate）。
 *
 * <p>分层：infrastructure。</p>
 */
@Repository
public class InferenceRouteQualitySampleRepositoryImpl implements InferenceRouteQualitySampleRepository {

    private final JdbcTemplate jdbc;

    public InferenceRouteQualitySampleRepositoryImpl(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public InferenceRouteQualitySample save(InferenceRouteQualitySample sample) {
        if (sample.getId() == null) {
            sample.setId(IdWorker.getId());
        }
        OffsetDateTime now = OffsetDateTime.now();
        jdbc.update("""
                INSERT INTO inference_route_quality_sample
                  (id, tenant_id, route_id, endpoint_id, branch, session_id, source, passed,
                   score, reason, judge_model, latency_ms, created_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """, sample.getId(), sample.getTenantId(), sample.getRouteId(), sample.getEndpointId(),
                sample.getBranch(), sample.getSessionId(), sample.getSource(), sample.isPassed(),
                sample.getScore(), sample.getReason(), sample.getJudgeModel(), sample.getLatencyMs(),
                now);
        sample.setCreatedAt(now);
        return sample;
    }

    @Override
    public Summary summary(Long tenantId, Long routeId, String source, OffsetDateTime since) {
        return jdbc.queryForObject("""
                SELECT COUNT(*) AS samples,
                       COALESCE(SUM(CASE WHEN passed THEN 0 ELSE 1 END), 0) AS failures
                FROM inference_route_quality_sample
                WHERE tenant_id=? AND route_id=? AND source=? AND created_at>=?
                """, (rs, rowNum) -> new Summary(rs.getInt("samples"), rs.getInt("failures")),
                tenantId, routeId, source, since);
    }
}
