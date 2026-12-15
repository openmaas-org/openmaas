/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.dataset.infrastructure.persistence.converter;

import com.maas.common.core.enums.WireEnums;

import com.maas.dataset.domain.entity.Dataset;
import com.maas.dataset.domain.vo.DataFormat;
import com.maas.dataset.domain.vo.DatasetPurpose;
import com.maas.dataset.domain.vo.DatasetReleaseStatus;
import com.maas.dataset.domain.vo.DatasetStatus;
import com.maas.dataset.domain.vo.TaskType;
import com.maas.dataset.infrastructure.persistence.po.DatasetPO;

/**
 * 数据集领域对象与持久化对象互转。
 *
 * <p>分层：infrastructure。</p>
 */
public final class DatasetConverter {

    private DatasetConverter() {
    }

    /**
     * PO → 领域对象。
     *
     * @param po 持久化对象
     * @return 领域对象，po 为 null 时返回 null
     */
    public static Dataset toDomain(DatasetPO po) {
        if (po == null) {
            return null;
        }
        Dataset dataset = new Dataset();
        dataset.setId(po.getId());
        dataset.setAssetId(po.getAssetId());
        dataset.setName(po.getName());
        dataset.setDisplayName(po.getDisplayName());
        dataset.setTaskType(po.getTaskType() == null ? null : WireEnums.safe(() -> TaskType.fromWire(po.getTaskType())));
        dataset.setModality(po.getModality());
        dataset.setFormat(po.getFormat() == null ? null : WireEnums.safe(() -> DataFormat.fromWire(po.getFormat())));
        dataset.setLayout(po.getLayout());
        dataset.setSchemaJson(po.getSchemaJson());
        dataset.setVersion(po.getVersion());
        dataset.setIsLatest(po.getIsLatest());
        dataset.setStorageUri(po.getStorageUri());
        dataset.setRowCount(po.getRowCount());
        dataset.setSizeBytes(po.getSizeBytes());
        dataset.setChecksum(po.getChecksum());
        dataset.setLabelStudioProjectId(po.getLabelStudioProjectId());
        dataset.setAnnotationStatus(po.getAnnotationStatus());
        dataset.setStatus(po.getStatus() == null ? null : WireEnums.safe(() -> DatasetStatus.fromWire(po.getStatus())));
        dataset.setOrigin(po.getOrigin());
        dataset.setSourceRepoId(po.getSourceRepoId());
        dataset.setDescription(po.getDescription());
        dataset.setScanStatus(po.getScanStatus());
        dataset.setScanDisposition(po.getScanDisposition());
        dataset.setLicenseJson(po.getLicenseJson());
        dataset.setTagsJson(po.getTagsJson());
        dataset.setStatsJson(po.getStatsJson());
        dataset.setSplitJson(po.getSplitJson());
        dataset.setScanReportUri(po.getScanReportUri());
        dataset.setScannedAt(po.getScannedAt());
        dataset.setScanAckedAt(po.getScanAckedAt());
        dataset.setScanAckedBy(po.getScanAckedBy());
        dataset.setScanAckNote(po.getScanAckNote());
        dataset.setProvenanceJson(po.getProvenanceJson());
        dataset.setIndexStatus(po.getIndexStatus());
        dataset.setIndexUri(po.getIndexUri());
        dataset.setIndexedAt(po.getIndexedAt());
        dataset.setPurpose(po.getPurpose() == null ? null
                : WireEnums.safe(() -> DatasetPurpose.fromWire(po.getPurpose())));
        dataset.setLeakageGroup(po.getLeakageGroup());
        dataset.setFrozenAt(po.getFrozenAt());
        dataset.setReleaseStatus(po.getReleaseStatus() == null ? null
                : WireEnums.safe(() -> DatasetReleaseStatus.fromWire(po.getReleaseStatus())));
        dataset.setReleasedAt(po.getReleasedAt());
        dataset.setWithdrawnAt(po.getWithdrawnAt());
        dataset.setWithdrawnReason(po.getWithdrawnReason());
        dataset.setSupersededByVersionId(po.getSupersededByVersionId());
        dataset.setManifestChecksum(po.getManifestChecksum());
        dataset.setCreatedAt(po.getCreatedAt());
        dataset.setUpdatedAt(po.getUpdatedAt());
        return dataset;
    }

    /**
     * 领域对象 → PO（不填充 createdAt/updatedAt，交由审计填充器处理）。
     *
     * @param dataset 领域对象
     * @return 持久化对象
     */
    public static DatasetPO toPO(Dataset dataset) {
        DatasetPO po = new DatasetPO();
        po.setId(dataset.getId());
        po.setAssetId(dataset.getAssetId());
        po.setName(dataset.getName());
        po.setDisplayName(dataset.getDisplayName());
        po.setTaskType(dataset.getTaskType() == null ? null : dataset.getTaskType().wire());
        po.setModality(dataset.getModality());
        po.setFormat(dataset.getFormat() == null ? null : dataset.getFormat().wire());
        po.setLayout(dataset.getLayout());
        po.setSchemaJson(dataset.getSchemaJson());
        po.setVersion(dataset.getVersion());
        po.setIsLatest(dataset.getIsLatest());
        po.setStorageUri(dataset.getStorageUri());
        po.setRowCount(dataset.getRowCount());
        po.setSizeBytes(dataset.getSizeBytes());
        po.setChecksum(dataset.getChecksum());
        po.setLabelStudioProjectId(dataset.getLabelStudioProjectId());
        po.setAnnotationStatus(dataset.getAnnotationStatus());
        po.setStatus(dataset.getStatus() == null ? null : dataset.getStatus().wire());
        po.setOrigin(dataset.getOrigin());
        po.setSourceRepoId(dataset.getSourceRepoId());
        po.setDescription(dataset.getDescription());
        po.setScanStatus(dataset.getScanStatus());
        po.setScanDisposition(dataset.getScanDisposition());
        po.setLicenseJson(dataset.getLicenseJson());
        po.setTagsJson(dataset.getTagsJson());
        po.setStatsJson(dataset.getStatsJson());
        po.setSplitJson(dataset.getSplitJson());
        po.setScanReportUri(dataset.getScanReportUri());
        po.setScannedAt(dataset.getScannedAt());
        po.setScanAckedAt(dataset.getScanAckedAt());
        po.setScanAckedBy(dataset.getScanAckedBy());
        po.setScanAckNote(dataset.getScanAckNote());
        po.setProvenanceJson(dataset.getProvenanceJson());
        po.setIndexStatus(dataset.getIndexStatus());
        po.setIndexUri(dataset.getIndexUri());
        po.setIndexedAt(dataset.getIndexedAt());
        po.setPurpose(dataset.getPurpose() == null ? null : dataset.getPurpose().wire());
        po.setLeakageGroup(dataset.getLeakageGroup());
        po.setFrozenAt(dataset.getFrozenAt());
        po.setReleaseStatus(dataset.getReleaseStatus() == null ? null : dataset.getReleaseStatus().wire());
        po.setReleasedAt(dataset.getReleasedAt());
        po.setWithdrawnAt(dataset.getWithdrawnAt());
        po.setWithdrawnReason(dataset.getWithdrawnReason());
        po.setSupersededByVersionId(dataset.getSupersededByVersionId());
        po.setManifestChecksum(dataset.getManifestChecksum());
        return po;
    }
}
