/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.artifact.domain.entity;

import com.maas.artifact.domain.vo.ArtifactStage;
import com.maas.artifact.domain.vo.ArtifactStatus;
import com.maas.artifact.domain.vo.ArtifactType;

import java.time.OffsetDateTime;

/**
 * 模型制品聚合根。
 *
 * <p>分层：domain。承载制品元信息与阶段晋级规则（DEV→STAGING→PROD）。</p>
 */
public class ModelArtifact {

    private Long id;
    private String name;
    private ArtifactType artifactType;
    private String sourceType;
    private Long sourceJobId;
    private Long baseModelId;
    private Long parentArtifactId;
    private String storageUri;
    private String format;
    private Long sizeBytes;
    private String checksum;
    private String sourceHash;
    private ArtifactStage stage;
    private String evalSummaryJson;
    private String modelCardJson;
    private String metricsJson;
    private String mode;
    private String precision;
    private String filesJson;
    private ArtifactStatus status;
    private String description;
    private String publicModelCardJson;
    private String publicationStatus;
    private String publicationTarget;
    private OffsetDateTime publicationUpdatedAt;
    private String publicationSubmittedBy;
    private OffsetDateTime publicationSubmittedAt;
    private String publicationReviewedBy;
    private OffsetDateTime publicationReviewedAt;
    private String publicationReviewNote;
    private Integer publicationVersion;
    private OffsetDateTime publicationPublishedAt;
    private OffsetDateTime createdAt;
    private OffsetDateTime updatedAt;

    /**
     * 晋级阶段（只允许前进）。
     *
     * @param target 目标阶段
     * @throws IllegalStateException 目标不高于当前阶段时
     */
    public void promote(ArtifactStage target) {
        if (target.order() <= stage.order()) {
            throw new IllegalStateException("cannot promote backward or same: " + stage + " -> " + target);
        }
        this.stage = target;
    }

    /** 标记可用。 */
    public void markAvailable() {
        this.status = ArtifactStatus.AVAILABLE;
    }

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public ArtifactType getArtifactType() {
        return artifactType;
    }

    public void setArtifactType(ArtifactType artifactType) {
        this.artifactType = artifactType;
    }

    public String getSourceType() {
        return sourceType;
    }

    public void setSourceType(String sourceType) {
        this.sourceType = sourceType;
    }

    public Long getSourceJobId() {
        return sourceJobId;
    }

    public void setSourceJobId(Long sourceJobId) {
        this.sourceJobId = sourceJobId;
    }

    public Long getBaseModelId() {
        return baseModelId;
    }

    public void setBaseModelId(Long baseModelId) {
        this.baseModelId = baseModelId;
    }

    public Long getParentArtifactId() {
        return parentArtifactId;
    }

    public void setParentArtifactId(Long parentArtifactId) {
        this.parentArtifactId = parentArtifactId;
    }

    public String getStorageUri() {
        return storageUri;
    }

    public void setStorageUri(String storageUri) {
        this.storageUri = storageUri;
    }

    public String getFormat() {
        return format;
    }

    public void setFormat(String format) {
        this.format = format;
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

    public String getSourceHash() {
        return sourceHash;
    }

    public void setSourceHash(String sourceHash) {
        this.sourceHash = sourceHash;
    }

    public ArtifactStage getStage() {
        return stage;
    }

    public void setStage(ArtifactStage stage) {
        this.stage = stage;
    }

    public String getEvalSummaryJson() {
        return evalSummaryJson;
    }

    public void setEvalSummaryJson(String evalSummaryJson) {
        this.evalSummaryJson = evalSummaryJson;
    }

    public String getModelCardJson() {
        return modelCardJson;
    }

    public void setModelCardJson(String modelCardJson) {
        this.modelCardJson = modelCardJson;
    }

    public String getMetricsJson() {
        return metricsJson;
    }

    public void setMetricsJson(String metricsJson) {
        this.metricsJson = metricsJson;
    }

    public String getMode() {
        return mode;
    }

    public void setMode(String mode) {
        this.mode = mode;
    }

    public String getPrecision() {
        return precision;
    }

    public void setPrecision(String precision) {
        this.precision = precision;
    }

    public String getFilesJson() {
        return filesJson;
    }

    public void setFilesJson(String filesJson) {
        this.filesJson = filesJson;
    }

    public ArtifactStatus getStatus() {
        return status;
    }

    public void setStatus(ArtifactStatus status) {
        this.status = status;
    }

    public String getDescription() {
        return description;
    }

    public void setDescription(String description) {
        this.description = description;
    }

    public String getPublicModelCardJson() { return publicModelCardJson; }
    public void setPublicModelCardJson(String publicModelCardJson) { this.publicModelCardJson = publicModelCardJson; }
    public String getPublicationStatus() { return publicationStatus; }
    public void setPublicationStatus(String publicationStatus) { this.publicationStatus = publicationStatus; }
    public String getPublicationTarget() { return publicationTarget; }
    public void setPublicationTarget(String publicationTarget) { this.publicationTarget = publicationTarget; }
    public OffsetDateTime getPublicationUpdatedAt() { return publicationUpdatedAt; }
    public void setPublicationUpdatedAt(OffsetDateTime publicationUpdatedAt) { this.publicationUpdatedAt = publicationUpdatedAt; }

    public String getPublicationSubmittedBy() { return publicationSubmittedBy; }
    public void setPublicationSubmittedBy(String publicationSubmittedBy) { this.publicationSubmittedBy = publicationSubmittedBy; }
    public OffsetDateTime getPublicationSubmittedAt() { return publicationSubmittedAt; }
    public void setPublicationSubmittedAt(OffsetDateTime publicationSubmittedAt) { this.publicationSubmittedAt = publicationSubmittedAt; }
    public String getPublicationReviewedBy() { return publicationReviewedBy; }
    public void setPublicationReviewedBy(String publicationReviewedBy) { this.publicationReviewedBy = publicationReviewedBy; }
    public OffsetDateTime getPublicationReviewedAt() { return publicationReviewedAt; }
    public void setPublicationReviewedAt(OffsetDateTime publicationReviewedAt) { this.publicationReviewedAt = publicationReviewedAt; }
    public String getPublicationReviewNote() { return publicationReviewNote; }
    public void setPublicationReviewNote(String publicationReviewNote) { this.publicationReviewNote = publicationReviewNote; }
    public Integer getPublicationVersion() { return publicationVersion; }
    public void setPublicationVersion(Integer publicationVersion) { this.publicationVersion = publicationVersion; }
    public OffsetDateTime getPublicationPublishedAt() { return publicationPublishedAt; }
    public void setPublicationPublishedAt(OffsetDateTime publicationPublishedAt) { this.publicationPublishedAt = publicationPublishedAt; }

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
}
