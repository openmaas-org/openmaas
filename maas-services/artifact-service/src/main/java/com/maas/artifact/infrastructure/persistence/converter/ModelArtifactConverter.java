/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.artifact.infrastructure.persistence.converter;

import com.maas.common.core.enums.WireEnums;

import com.maas.artifact.domain.entity.ModelArtifact;
import com.maas.artifact.domain.vo.ArtifactStage;
import com.maas.artifact.domain.vo.ArtifactStatus;
import com.maas.artifact.domain.vo.ArtifactType;
import com.maas.artifact.infrastructure.persistence.po.ModelArtifactPO;

/**
 * 制品领域对象与持久化对象互转。
 *
 * <p>分层：infrastructure。</p>
 */
public final class ModelArtifactConverter {

    private ModelArtifactConverter() {
    }

    /**
     * PO → 领域对象。
     *
     * @param po 持久化对象
     * @return 领域对象，po 为 null 时返回 null
     */
    public static ModelArtifact toDomain(ModelArtifactPO po) {
        if (po == null) {
            return null;
        }
        ModelArtifact artifact = new ModelArtifact();
        artifact.setId(po.getId());
        artifact.setName(po.getName());
        artifact.setArtifactType(po.getArtifactType() == null ? null : WireEnums.safe(() -> ArtifactType.fromWire(po.getArtifactType())));
        artifact.setSourceType(po.getSourceType());
        artifact.setSourceJobId(po.getSourceJobId());
        artifact.setBaseModelId(po.getBaseModelId());
        artifact.setParentArtifactId(po.getParentArtifactId());
        artifact.setStorageUri(po.getStorageUri());
        artifact.setFormat(po.getFormat());
        artifact.setSizeBytes(po.getSizeBytes());
        artifact.setChecksum(po.getChecksum());
        artifact.setSourceHash(po.getSourceHash());
        artifact.setStage(po.getStage() == null ? null : WireEnums.safe(() -> ArtifactStage.fromWire(po.getStage())));
        artifact.setEvalSummaryJson(po.getEvalSummaryJson());
        artifact.setModelCardJson(po.getModelCardJson());
        artifact.setMetricsJson(po.getMetricsJson());
        artifact.setMode(po.getMode());
        artifact.setPrecision(po.getPrecision());
        artifact.setFilesJson(po.getFilesJson());
        artifact.setStatus(po.getStatus() == null ? null : WireEnums.safe(() -> ArtifactStatus.fromWire(po.getStatus())));
        artifact.setDescription(po.getDescription());
        artifact.setPublicModelCardJson(po.getPublicModelCardJson());
        artifact.setPublicationStatus(po.getPublicationStatus());
        artifact.setPublicationTarget(po.getPublicationTarget());
        artifact.setPublicationUpdatedAt(po.getPublicationUpdatedAt());
        artifact.setPublicationSubmittedBy(po.getPublicationSubmittedBy());
        artifact.setPublicationSubmittedAt(po.getPublicationSubmittedAt());
        artifact.setPublicationReviewedBy(po.getPublicationReviewedBy());
        artifact.setPublicationReviewedAt(po.getPublicationReviewedAt());
        artifact.setPublicationReviewNote(po.getPublicationReviewNote());
        artifact.setPublicationVersion(po.getPublicationVersion());
        artifact.setPublicationPublishedAt(po.getPublicationPublishedAt());
        artifact.setCreatedAt(po.getCreatedAt());
        artifact.setUpdatedAt(po.getUpdatedAt());
        return artifact;
    }

    /**
     * 领域对象 → PO（不填充 createdAt/updatedAt）。
     *
     * @param artifact 领域对象
     * @return 持久化对象
     */
    public static ModelArtifactPO toPO(ModelArtifact artifact) {
        ModelArtifactPO po = new ModelArtifactPO();
        po.setId(artifact.getId());
        po.setName(artifact.getName());
        po.setArtifactType(artifact.getArtifactType() == null ? null : artifact.getArtifactType().wire());
        po.setSourceType(artifact.getSourceType());
        po.setSourceJobId(artifact.getSourceJobId());
        po.setBaseModelId(artifact.getBaseModelId());
        po.setParentArtifactId(artifact.getParentArtifactId());
        po.setStorageUri(artifact.getStorageUri());
        po.setFormat(artifact.getFormat());
        po.setSizeBytes(artifact.getSizeBytes());
        po.setChecksum(artifact.getChecksum());
        po.setSourceHash(artifact.getSourceHash());
        po.setStage(artifact.getStage() == null ? null : artifact.getStage().wire());
        po.setEvalSummaryJson(artifact.getEvalSummaryJson());
        po.setModelCardJson(artifact.getModelCardJson());
        po.setMetricsJson(artifact.getMetricsJson());
        po.setMode(artifact.getMode());
        po.setPrecision(artifact.getPrecision());
        po.setFilesJson(artifact.getFilesJson());
        po.setStatus(artifact.getStatus() == null ? null : artifact.getStatus().wire());
        po.setDescription(artifact.getDescription());
        po.setPublicModelCardJson(artifact.getPublicModelCardJson());
        po.setPublicationStatus(artifact.getPublicationStatus());
        po.setPublicationTarget(artifact.getPublicationTarget());
        po.setPublicationUpdatedAt(artifact.getPublicationUpdatedAt());
        po.setPublicationSubmittedBy(artifact.getPublicationSubmittedBy());
        po.setPublicationSubmittedAt(artifact.getPublicationSubmittedAt());
        po.setPublicationReviewedBy(artifact.getPublicationReviewedBy());
        po.setPublicationReviewedAt(artifact.getPublicationReviewedAt());
        po.setPublicationReviewNote(artifact.getPublicationReviewNote());
        po.setPublicationVersion(artifact.getPublicationVersion());
        po.setPublicationPublishedAt(artifact.getPublicationPublishedAt());
        return po;
    }
}
