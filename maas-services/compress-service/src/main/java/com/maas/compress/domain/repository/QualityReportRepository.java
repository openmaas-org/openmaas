/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.compress.domain.repository;

import com.maas.compress.domain.entity.QualityReport;

import java.util.List;
import java.util.Optional;

/**
 * 质量报告快照仓储。
 *
 * <p>分层：domain。</p>
 */
public interface QualityReportRepository {

    /** 保存快照。 */
    QualityReport save(QualityReport report);

    /** 按租户与 ID 查询。 */
    Optional<QualityReport> findById(Long tenantId, Long id);

    /** 按校验和幂等查询。 */
    Optional<QualityReport> findByChecksum(Long tenantId, String domain, String scopeType,
                                           Long scopeId, String reportType, String profileRef,
                                           String checksum);

    /** 查询报告列表（倒序）。 */
    List<QualityReport> list(Long tenantId, String domain, String scopeType, Long scopeId,
                             String reportType, String profileRef, int limit);
}
