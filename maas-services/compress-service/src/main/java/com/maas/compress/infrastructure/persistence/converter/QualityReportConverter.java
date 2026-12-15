/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.compress.infrastructure.persistence.converter;

import com.maas.compress.domain.entity.QualityReport;
import com.maas.compress.infrastructure.persistence.po.QualityReportPO;

/** 质量报告 PO/领域转换。 */
public final class QualityReportConverter {

    private QualityReportConverter() {
    }

    /** PO → 领域。 */
    public static QualityReport toDomain(QualityReportPO po) {
        if (po == null) {
            return null;
        }
        QualityReport report = new QualityReport();
        report.setId(po.getId());
        report.setTenantId(po.getTenantId());
        report.setDomain(po.getDomain());
        report.setScopeType(po.getScopeType());
        report.setScopeId(po.getScopeId());
        report.setReportType(po.getReportType());
        report.setProfileRef(po.getProfileRef());
        report.setStatus(po.getStatus());
        report.setSchemaVersion(po.getSchemaVersion());
        report.setSourceUri(po.getSourceUri());
        report.setChecksum(po.getChecksum());
        report.setEvalSetId(po.getEvalSetId());
        report.setDatasetChecksum(po.getDatasetChecksum());
        report.setGoldenReleaseVersion(po.getGoldenReleaseVersion());
        report.setCalibrationDatasetId(po.getCalibrationDatasetId());
        report.setCalibrationChecksum(po.getCalibrationChecksum());
        report.setLegacyUnlinked(Boolean.TRUE.equals(po.getLegacyUnlinked()));
        report.setPayload(po.getPayload());
        report.setImportedBy(po.getImportedBy());
        report.setImportedAt(po.getImportedAt());
        return report;
    }

    /** 领域 → PO。 */
    public static QualityReportPO toPO(QualityReport report) {
        QualityReportPO po = new QualityReportPO();
        po.setId(report.getId());
        po.setTenantId(report.getTenantId());
        po.setDomain(report.getDomain());
        po.setScopeType(report.getScopeType());
        po.setScopeId(report.getScopeId());
        po.setReportType(report.getReportType());
        po.setProfileRef(report.getProfileRef());
        po.setStatus(report.getStatus());
        po.setSchemaVersion(report.getSchemaVersion());
        po.setSourceUri(report.getSourceUri());
        po.setChecksum(report.getChecksum());
        po.setEvalSetId(report.getEvalSetId());
        po.setDatasetChecksum(report.getDatasetChecksum());
        po.setGoldenReleaseVersion(report.getGoldenReleaseVersion());
        po.setCalibrationDatasetId(report.getCalibrationDatasetId());
        po.setCalibrationChecksum(report.getCalibrationChecksum());
        po.setLegacyUnlinked(report.isLegacyUnlinked());
        po.setPayload(report.getPayload());
        po.setImportedBy(report.getImportedBy());
        po.setImportedAt(report.getImportedAt());
        return po;
    }
}
