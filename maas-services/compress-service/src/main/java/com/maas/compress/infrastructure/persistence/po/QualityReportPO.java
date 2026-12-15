/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.compress.infrastructure.persistence.po;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import java.time.OffsetDateTime;

/** 质量报告快照 PO。 */
@TableName("quality_report")
public class QualityReportPO {
    @TableId(type = IdType.ASSIGN_ID)
    private Long id;
    private Long tenantId;
    private String domain;
    private String scopeType;
    private Long scopeId;
    private String reportType;
    private String profileRef;
    private String status;
    private String schemaVersion;
    private String sourceUri;
    private String checksum;
    private Long evalSetId;
    private String datasetChecksum;
    private String goldenReleaseVersion;
    private Long calibrationDatasetId;
    private String calibrationChecksum;
    private Boolean legacyUnlinked;
    private String payload;
    private String importedBy;
    private OffsetDateTime importedAt;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Long getTenantId() { return tenantId; }
    public void setTenantId(Long tenantId) { this.tenantId = tenantId; }
    public String getDomain() { return domain; }
    public void setDomain(String domain) { this.domain = domain; }
    public String getScopeType() { return scopeType; }
    public void setScopeType(String scopeType) { this.scopeType = scopeType; }
    public Long getScopeId() { return scopeId; }
    public void setScopeId(Long scopeId) { this.scopeId = scopeId; }
    public String getReportType() { return reportType; }
    public void setReportType(String reportType) { this.reportType = reportType; }
    public String getProfileRef() { return profileRef; }
    public void setProfileRef(String profileRef) { this.profileRef = profileRef; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public String getSchemaVersion() { return schemaVersion; }
    public void setSchemaVersion(String schemaVersion) { this.schemaVersion = schemaVersion; }
    public String getSourceUri() { return sourceUri; }
    public void setSourceUri(String sourceUri) { this.sourceUri = sourceUri; }
    public String getChecksum() { return checksum; }
    public void setChecksum(String checksum) { this.checksum = checksum; }
    public Long getEvalSetId() { return evalSetId; }
    public void setEvalSetId(Long evalSetId) { this.evalSetId = evalSetId; }
    public String getDatasetChecksum() { return datasetChecksum; }
    public void setDatasetChecksum(String datasetChecksum) { this.datasetChecksum = datasetChecksum; }
    public String getGoldenReleaseVersion() { return goldenReleaseVersion; }
    public void setGoldenReleaseVersion(String goldenReleaseVersion) { this.goldenReleaseVersion = goldenReleaseVersion; }
    public Long getCalibrationDatasetId() { return calibrationDatasetId; }
    public void setCalibrationDatasetId(Long calibrationDatasetId) { this.calibrationDatasetId = calibrationDatasetId; }
    public String getCalibrationChecksum() { return calibrationChecksum; }
    public void setCalibrationChecksum(String calibrationChecksum) { this.calibrationChecksum = calibrationChecksum; }
    public Boolean getLegacyUnlinked() { return legacyUnlinked; }
    public void setLegacyUnlinked(Boolean legacyUnlinked) { this.legacyUnlinked = legacyUnlinked; }
    public String getPayload() { return payload; }
    public void setPayload(String payload) { this.payload = payload; }
    public String getImportedBy() { return importedBy; }
    public void setImportedBy(String importedBy) { this.importedBy = importedBy; }
    public OffsetDateTime getImportedAt() { return importedAt; }
    public void setImportedAt(OffsetDateTime importedAt) { this.importedAt = importedAt; }
}
