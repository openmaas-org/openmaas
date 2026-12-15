/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.dataset.domain.entity;

import com.maas.dataset.domain.vo.DataFormat;
import com.maas.dataset.domain.vo.DatasetPurpose;
import com.maas.dataset.domain.vo.DatasetReleaseStatus;
import com.maas.dataset.domain.vo.DatasetStatus;
import com.maas.dataset.domain.vo.TaskType;

import java.time.OffsetDateTime;

/**
 * 数据集聚合根。
 *
 * <p>分层：domain —— 纯业务模型，零框架依赖，不感知租户/持久化。</p>
 * <p>职责：承载数据集元信息与状态流转（注册、上传、校验、归档、软删）。</p>
 */
public class Dataset {

    private Long id;
    private Long assetId;
    private String name;
    private String displayName;
    private TaskType taskType;
    private String modality;
    private DataFormat format;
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
    private DatasetStatus status;
    private String origin;
    /** 注册来源仓库 ID（HF/ModelScope org/name），可空。 */
    private String sourceRepoId;
    private String description;
    /** 收尾扫描状态（ready/warn/blocked/failed/... ），可空。 */
    private String scanStatus;
    /** 收尾扫描处置（allow/warn/block/quarantine）。 */
    private String scanDisposition;
    private String licenseJson;
    /** 标签 JSON 字符串数组。 */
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
    private DatasetPurpose purpose;
    /** 泄漏分组；同组禁止跨校准/金标/训练切分。 */
    private String leakageGroup;
    /** 冻结时间；金标/保真集冻结后可空。 */
    private OffsetDateTime frozenAt;
    /** 发布状态。 */
    private DatasetReleaseStatus releaseStatus;
    /** 发布时间。 */
    private OffsetDateTime releasedAt;
    /** 撤回时间。 */
    private OffsetDateTime withdrawnAt;
    /** 撤回原因。 */
    private String withdrawnReason;
    /** 被哪个版本替代。 */
    private Long supersededByVersionId;
    /** manifest SHA-256。 */
    private String manifestChecksum;
    private OffsetDateTime createdAt;
    private OffsetDateTime updatedAt;

    /**
     * 回填收尾扫描结果。
     *
     * @param scanStatus      扫描状态
     * @param scanDisposition 处置
     * @param licenseJson     许可 JSON
     * @param statsJson       统计 JSON
     * @param splitJson       split 结构 JSON
     * @param reportUri       报告地址
     */
    public void markScanned(String scanStatus, String scanDisposition, String licenseJson,
                            String statsJson, String splitJson, String reportUri) {
        this.scanStatus = scanStatus;
        this.scanDisposition = scanDisposition;
        this.licenseJson = licenseJson;
        this.statsJson = statsJson;
        this.splitJson = splitJson;
        this.scanReportUri = reportUri;
        this.scannedAt = OffsetDateTime.now();
        this.scanAckedAt = null;
        this.scanAckedBy = null;
        this.scanAckNote = null;
    }

    /**
     * 标记进入上传中。
     *
     * @throws IllegalStateException 已归档时
     */
    public void markUploading() {
        requireNotArchived();
        this.status = DatasetStatus.UPLOADING;
    }

    /**
     * 回写上传产物并进入校验中。
     *
     * @param storageUri MinIO 存储地址
     * @param sizeBytes  文件体积（字节）
     * @param checksum   文件 sha256
     */
    public void markUploaded(String storageUri, long sizeBytes, String checksum) {
        requireNotArchived();
        this.storageUri = storageUri;
        this.sizeBytes = sizeBytes;
        this.checksum = checksum;
        this.status = DatasetStatus.VALIDATING;
    }

    /**
     * 校验通过。
     *
     * @param rowCount 样本行数，可为空（如 parquet 未解析）
     */
    public void markAvailable(Long rowCount) {
        this.rowCount = rowCount;
        this.status = DatasetStatus.AVAILABLE;
    }

    /**
     * 导入成功：回写存储地址/大小/校验和/样本数并置为可用。
     *
     * @param storageUri 对象存储前缀
     * @param sizeBytes  体积
     * @param checksum   校验和
     * @param rowCount   样本数，可空
     */
    public void markImported(String storageUri, Long sizeBytes, String checksum, Long rowCount) {
        this.storageUri = storageUri;
        this.sizeBytes = sizeBytes;
        this.checksum = checksum;
        this.rowCount = rowCount;
        this.status = DatasetStatus.AVAILABLE;
    }

    /** 校验失败。 */
    public void markInvalid() {
        this.status = DatasetStatus.INVALID;
    }

    /** 归档。 */
    public void archive() {
        this.status = DatasetStatus.ARCHIVED;
    }

    /** 标记进入校验中（重新校验时调用）。 */
    public void markValidating() {
        requireNotArchived();
        this.status = DatasetStatus.VALIDATING;
    }

    /** 更新描述性字段（不含名称/版本/存储/状态）。 */
    public void updateBasic(String description, String modality, String schemaJson) {
        this.description = description;
        this.modality = modality;
        this.schemaJson = schemaJson;
    }

    /** 断言未归档。 */
    private void requireNotArchived() {
        if (status == DatasetStatus.ARCHIVED) {
            throw new IllegalStateException("archived dataset is immutable");
        }
    }

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public Long getAssetId() {
        return assetId;
    }

    public void setAssetId(Long assetId) {
        this.assetId = assetId;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public String getDisplayName() {
        return displayName;
    }

    public void setDisplayName(String displayName) {
        this.displayName = displayName;
    }

    public TaskType getTaskType() {
        return taskType;
    }

    public void setTaskType(TaskType taskType) {
        this.taskType = taskType;
    }

    public String getModality() {
        return modality;
    }

    public void setModality(String modality) {
        this.modality = modality;
    }

    public DataFormat getFormat() {
        return format;
    }

    public void setFormat(DataFormat format) {
        this.format = format;
    }

    public String getLayout() {
        return layout;
    }

    public void setLayout(String layout) {
        this.layout = layout;
    }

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

    public DatasetStatus getStatus() {
        return status;
    }

    public void setStatus(DatasetStatus status) {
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

    public DatasetPurpose getPurpose() { return purpose; }
    public void setPurpose(DatasetPurpose purpose) { this.purpose = purpose; }
    public String getLeakageGroup() { return leakageGroup; }
    public void setLeakageGroup(String leakageGroup) { this.leakageGroup = leakageGroup; }
    public OffsetDateTime getFrozenAt() { return frozenAt; }
    public void setFrozenAt(OffsetDateTime frozenAt) { this.frozenAt = frozenAt; }
    public DatasetReleaseStatus getReleaseStatus() { return releaseStatus; }
    public void setReleaseStatus(DatasetReleaseStatus releaseStatus) { this.releaseStatus = releaseStatus; }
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
}
