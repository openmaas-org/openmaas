/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.dataset.infrastructure.persistence.po;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;

import java.time.OffsetDateTime;

/**
 * 数据集持久化对象（dataset）。
 *
 * <p>分层：infrastructure。注意：本表 {@code version} 为业务版本号，不使用乐观锁。</p>
 */
@TableName(value = "dataset", autoResultMap = true)
public class DatasetPO {

    @TableId(type = IdType.ASSIGN_ID)
    private Long id;

    /** 租户 ID：插入时由租户拦截器自动注入。 */
    private Long tenantId;

    private Long assetId;
    private String name;
    private String displayName;
    private String taskType;
    private String modality;
    private String format;
    private String layout;
    private String schemaJson;
    private Integer version;
    private Boolean isLatest;
    private String storageUri;
    private Long rowCount;
    private Long sizeBytes;
    private String checksum;
    private Long labelStudioProjectId;
    private String annotationStatus;
    private String status;
    private String origin;

    /** 注册来源仓库 ID（HF/ModelScope org/name）。 */
    private String sourceRepoId;
    private String description;
    private String scanStatus;
    private String scanDisposition;
    private String licenseJson;
    private String tagsJson;
    private String statsJson;
    private String splitJson;
    private String scanReportUri;
    private OffsetDateTime scannedAt;
    private OffsetDateTime scanAckedAt;
    private Long scanAckedBy;
    private String scanAckNote;
    private String provenanceJson;
    private String indexStatus;
    private String indexUri;
    private OffsetDateTime indexedAt;
    /** 数据用途；空表示未分类。 */
    private String purpose;
    /** 泄漏分组。 */
    private String leakageGroup;
    /** 冻结时间。 */
    private OffsetDateTime frozenAt;
    /** 发布状态。 */
    private String releaseStatus;
    /** 发布时间。 */
    private OffsetDateTime releasedAt;
    /** 撤回时间。 */
    private OffsetDateTime withdrawnAt;
    /** 撤回原因。 */
    private String withdrawnReason;
    /** 替代版本。 */
    private Long supersededByVersionId;
    /** manifest SHA-256。 */
    private String manifestChecksum;

    @TableField(fill = FieldFill.INSERT)
    private OffsetDateTime createdAt;

    @TableField(fill = FieldFill.INSERT_UPDATE)
    private OffsetDateTime updatedAt;

    private Long createdBy;
    private Long updatedBy;

    @TableLogic
    private Integer deleted;

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public Long getTenantId() {
        return tenantId;
    }

    public void setTenantId(Long tenantId) {
        this.tenantId = tenantId;
    }

    public Long getAssetId() { return assetId; }
    public void setAssetId(Long assetId) { this.assetId = assetId; }
    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public String getDisplayName() { return displayName; }
    public void setDisplayName(String displayName) { this.displayName = displayName; }

    public String getTaskType() {
        return taskType;
    }

    public void setTaskType(String taskType) {
        this.taskType = taskType;
    }

    public String getModality() {
        return modality;
    }

    public void setModality(String modality) {
        this.modality = modality;
    }

    public String getFormat() {
        return format;
    }

    public void setFormat(String format) {
        this.format = format;
    }

    public String getLayout() { return layout; }

    public void setLayout(String layout) { this.layout = layout; }

    public String getSchemaJson() {
        return schemaJson;
    }

    public void setSchemaJson(String schemaJson) {
        this.schemaJson = schemaJson;
    }

    public Integer getVersion() {
        return version;
    }

    public void setVersion(Integer version) {
        this.version = version;
    }

    public Boolean getIsLatest() {
        return isLatest;
    }

    public void setIsLatest(Boolean isLatest) {
        this.isLatest = isLatest;
    }

    public String getStorageUri() {
        return storageUri;
    }

    public void setStorageUri(String storageUri) {
        this.storageUri = storageUri;
    }

    public Long getRowCount() {
        return rowCount;
    }

    public void setRowCount(Long rowCount) {
        this.rowCount = rowCount;
    }

    public Long getSizeBytes() {
        return sizeBytes;
    }

    public void setSizeBytes(Long sizeBytes) {
        this.sizeBytes = sizeBytes;
    }

    public String getChecksum() {
        return checksum;
    }

    public void setChecksum(String checksum) {
        this.checksum = checksum;
    }

    public Long getLabelStudioProjectId() {
        return labelStudioProjectId;
    }

    public void setLabelStudioProjectId(Long labelStudioProjectId) {
        this.labelStudioProjectId = labelStudioProjectId;
    }

    public String getAnnotationStatus() {
        return annotationStatus;
    }

    public void setAnnotationStatus(String annotationStatus) {
        this.annotationStatus = annotationStatus;
    }

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        this.status = status;
    }

    public String getOrigin() {
        return origin;
    }

    public void setOrigin(String origin) {
        this.origin = origin;
    }

    public String getSourceRepoId() {
        return sourceRepoId;
    }

    public void setSourceRepoId(String sourceRepoId) {
        this.sourceRepoId = sourceRepoId;
    }

    public String getDescription() {
        return description;
    }

    public void setDescription(String description) {
        this.description = description;
    }

    public String getScanStatus() {
        return scanStatus;
    }

    public void setScanStatus(String scanStatus) {
        this.scanStatus = scanStatus;
    }

    public String getScanDisposition() {
        return scanDisposition;
    }

    public void setScanDisposition(String scanDisposition) {
        this.scanDisposition = scanDisposition;
    }

    public String getLicenseJson() {
        return licenseJson;
    }

    public void setLicenseJson(String licenseJson) {
        this.licenseJson = licenseJson;
    }

    public String getTagsJson() {
        return tagsJson;
    }

    public void setTagsJson(String tagsJson) {
        this.tagsJson = tagsJson;
    }

    public String getStatsJson() {
        return statsJson;
    }

    public void setStatsJson(String statsJson) {
        this.statsJson = statsJson;
    }

    public String getSplitJson() {
        return splitJson;
    }

    public void setSplitJson(String splitJson) {
        this.splitJson = splitJson;
    }

    public String getScanReportUri() {
        return scanReportUri;
    }

    public void setScanReportUri(String scanReportUri) {
        this.scanReportUri = scanReportUri;
    }

    public OffsetDateTime getScannedAt() {
        return scannedAt;
    }

    public void setScannedAt(OffsetDateTime scannedAt) {
        this.scannedAt = scannedAt;
    }

    public OffsetDateTime getScanAckedAt() {
        return scanAckedAt;
    }

    public void setScanAckedAt(OffsetDateTime scanAckedAt) {
        this.scanAckedAt = scanAckedAt;
    }

    public Long getScanAckedBy() {
        return scanAckedBy;
    }

    public void setScanAckedBy(Long scanAckedBy) {
        this.scanAckedBy = scanAckedBy;
    }

    public String getScanAckNote() {
        return scanAckNote;
    }

    public void setScanAckNote(String scanAckNote) {
        this.scanAckNote = scanAckNote;
    }

    public String getProvenanceJson() { return provenanceJson; }
    public void setProvenanceJson(String provenanceJson) { this.provenanceJson = provenanceJson; }

    public String getIndexStatus() { return indexStatus; }
    public void setIndexStatus(String indexStatus) { this.indexStatus = indexStatus; }
    public String getIndexUri() { return indexUri; }
    public void setIndexUri(String indexUri) { this.indexUri = indexUri; }
    public OffsetDateTime getIndexedAt() { return indexedAt; }
    public void setIndexedAt(OffsetDateTime indexedAt) { this.indexedAt = indexedAt; }
    public String getPurpose() { return purpose; }
    public void setPurpose(String purpose) { this.purpose = purpose; }
    public String getLeakageGroup() { return leakageGroup; }
    public void setLeakageGroup(String leakageGroup) { this.leakageGroup = leakageGroup; }
    public OffsetDateTime getFrozenAt() { return frozenAt; }
    public void setFrozenAt(OffsetDateTime frozenAt) { this.frozenAt = frozenAt; }
    public String getReleaseStatus() { return releaseStatus; }
    public void setReleaseStatus(String releaseStatus) { this.releaseStatus = releaseStatus; }
    public OffsetDateTime getReleasedAt() { return releasedAt; }
    public void setReleasedAt(OffsetDateTime releasedAt) { this.releasedAt = releasedAt; }
    public OffsetDateTime getWithdrawnAt() { return withdrawnAt; }
    public void setWithdrawnAt(OffsetDateTime withdrawnAt) { this.withdrawnAt = withdrawnAt; }
    public String getWithdrawnReason() { return withdrawnReason; }
    public void setWithdrawnReason(String withdrawnReason) { this.withdrawnReason = withdrawnReason; }
    public Long getSupersededByVersionId() { return supersededByVersionId; }
    public void setSupersededByVersionId(Long supersededByVersionId) { this.supersededByVersionId = supersededByVersionId; }
    public String getManifestChecksum() { return manifestChecksum; }
    public void setManifestChecksum(String manifestChecksum) { this.manifestChecksum = manifestChecksum; }

    public OffsetDateTime getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(OffsetDateTime createdAt) {
        this.createdAt = createdAt;
    }

    public OffsetDateTime getUpdatedAt() {
        return updatedAt;
    }

    public void setUpdatedAt(OffsetDateTime updatedAt) {
        this.updatedAt = updatedAt;
    }

    public Long getCreatedBy() {
        return createdBy;
    }

    public void setCreatedBy(Long createdBy) {
        this.createdBy = createdBy;
    }

    public Long getUpdatedBy() {
        return updatedBy;
    }

    public void setUpdatedBy(Long updatedBy) {
        this.updatedBy = updatedBy;
    }

    public Integer getDeleted() {
        return deleted;
    }

    public void setDeleted(Integer deleted) {
        this.deleted = deleted;
    }
}
