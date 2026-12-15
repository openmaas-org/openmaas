/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.compress.infrastructure.persistence.repository;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.maas.compress.domain.entity.QualityReport;
import com.maas.compress.domain.repository.QualityReportRepository;
import com.maas.compress.infrastructure.persistence.converter.QualityReportConverter;
import com.maas.compress.infrastructure.persistence.mapper.QualityReportMapper;
import com.maas.compress.infrastructure.persistence.po.QualityReportPO;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

/** 质量报告快照仓储实现。 */
@Repository
public class QualityReportRepositoryImpl implements QualityReportRepository {

    private final QualityReportMapper mapper;

    public QualityReportRepositoryImpl(QualityReportMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public QualityReport save(QualityReport report) {
        QualityReportPO po = QualityReportConverter.toPO(report);
        mapper.insert(po);
        return QualityReportConverter.toDomain(po);
    }

    @Override
    public Optional<QualityReport> findById(Long tenantId, Long id) {
        return Optional.ofNullable(mapper.selectOne(new LambdaQueryWrapper<QualityReportPO>()
                .eq(QualityReportPO::getTenantId, tenantId)
                .eq(QualityReportPO::getId, id)))
                .map(QualityReportConverter::toDomain);
    }

    @Override
    public Optional<QualityReport> findByChecksum(Long tenantId, String domain, String scopeType,
                                                  Long scopeId, String reportType, String profileRef,
                                                  String checksum) {
        return Optional.ofNullable(mapper.selectOne(new LambdaQueryWrapper<QualityReportPO>()
                .eq(QualityReportPO::getTenantId, tenantId)
                .eq(QualityReportPO::getDomain, domain)
                .eq(QualityReportPO::getScopeType, scopeType)
                .eq(scopeId != null, QualityReportPO::getScopeId, scopeId)
                .isNull(scopeId == null, QualityReportPO::getScopeId)
                .eq(QualityReportPO::getReportType, reportType)
                .eq(profileRef != null, QualityReportPO::getProfileRef, profileRef)
                .isNull(profileRef == null, QualityReportPO::getProfileRef)
                .eq(QualityReportPO::getChecksum, checksum)))
                .map(QualityReportConverter::toDomain);
    }

    @Override
    public List<QualityReport> list(Long tenantId, String domain, String scopeType, Long scopeId,
                                    String reportType, String profileRef, int limit) {
        LambdaQueryWrapper<QualityReportPO> wrapper = new LambdaQueryWrapper<QualityReportPO>()
                .eq(QualityReportPO::getTenantId, tenantId)
                .eq(domain != null, QualityReportPO::getDomain, domain)
                .eq(scopeType != null, QualityReportPO::getScopeType, scopeType)
                .eq(scopeId != null, QualityReportPO::getScopeId, scopeId)
                .eq(reportType != null, QualityReportPO::getReportType, reportType)
                .eq(profileRef != null, QualityReportPO::getProfileRef, profileRef)
                .orderByDesc(QualityReportPO::getImportedAt)
                .last("LIMIT " + Math.max(1, Math.min(200, limit)));
        return mapper.selectList(wrapper).stream().map(QualityReportConverter::toDomain).toList();
    }
}
