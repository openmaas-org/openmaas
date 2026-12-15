/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.image.domain.entity;

import com.maas.image.domain.vo.BuildStatus;

import java.time.OffsetDateTime;

/** 镜像构建任务（domain）。 */
public class BuildTask {

    private Long id;
    private Long specId;
    private String specJson;
    private BuildStatus status;
    private String nodeId;
    private String builderName;
    private String builderHost;
    private Integer progress;
    private String phase;
    private String imageRepository;
    private String imageDigest;
    private Long imageSizeBytes;
    private String errorCode;
    private String errorMessage;
    private Integer retryCount;
    private Integer maxRetries;
    private OffsetDateTime submittedAt;
    private OffsetDateTime startedAt;
    private OffsetDateTime finishedAt;
    private OffsetDateTime createdAt;
    private OffsetDateTime updatedAt;

    /** 进入构建。 */
    public void markRunning(String nodeId) {
        if (status != BuildStatus.PENDING && status != BuildStatus.FAILED) {
            throw new IllegalStateException("only pending/failed task can run, current: " + status);
        }
        this.status = BuildStatus.RUNNING;
        this.nodeId = nodeId;
        this.startedAt = OffsetDateTime.now();
        this.finishedAt = null;
        this.errorCode = null;
        this.errorMessage = null;
    }

    /** 标记成功并回写产物。 */
    public void markSucceeded(String repository, String digest, Long sizeBytes) {
        if (status != BuildStatus.RUNNING) {
            throw new IllegalStateException("only running task can succeed, current: " + status);
        }
        this.status = BuildStatus.SUCCEEDED;
        this.imageRepository = repository;
        this.imageDigest = digest;
        this.imageSizeBytes = sizeBytes;
        this.progress = 100;
        this.finishedAt = OffsetDateTime.now();
    }

    /** 标记失败。 */
    public void markFailed(String code, String message) {
        if (isTerminal()) {
            throw new IllegalStateException("task already terminal: " + status);
        }
        this.status = BuildStatus.FAILED;
        this.errorCode = code;
        this.errorMessage = message;
        this.finishedAt = OffsetDateTime.now();
    }

    /** 取消（非终态）。 */
    public void cancel() {
        if (isTerminal()) {
            throw new IllegalStateException("task already terminal: " + status);
        }
        this.status = BuildStatus.CANCELLED;
        this.finishedAt = OffsetDateTime.now();
    }

    /** 重试（FAILED→PENDING，计数 +1）。 */
    public void beginRetry() {
        if (status != BuildStatus.FAILED) {
            throw new IllegalStateException("only failed task can retry, current: " + status);
        }
        this.retryCount = (retryCount == null ? 0 : retryCount) + 1;
        this.status = BuildStatus.PENDING;
        this.progress = 0;
        this.phase = null;
        this.errorCode = null;
        this.errorMessage = null;
        this.startedAt = null;
        this.finishedAt = null;
    }

    /** 是否终态。 */
    public boolean isTerminal() {
        return status != null && status.isTerminal();
    }

    /** 是否可重试。 */
    public boolean canRetry() {
        int used = retryCount == null ? 0 : retryCount;
        int max = maxRetries == null ? 3 : maxRetries;
        return used < max;
    }

    private String specHash;
    private String reason;
    private String outputRepository;
    private String dockerfile;
    private String source;
    private String actor;
    private String errorClass;
    private java.time.OffsetDateTime nextRetryAt;
    private Integer version;

    public String getSpecHash() { return specHash; }
    public String getDockerfile() { return dockerfile; }
    public void setDockerfile(String dockerfile) { this.dockerfile = dockerfile; }
    public String getSource() { return source; }
    public void setSource(String source) { this.source = source; }
    public String getActor() { return actor; }
    public void setActor(String actor) { this.actor = actor; }
    public String getOutputRepository() { return outputRepository; }
    public void setOutputRepository(String outputRepository) { this.outputRepository = outputRepository; }
    public String getReason() { return reason; }
    public void setReason(String reason) { this.reason = reason; }
    public void setSpecHash(String specHash) { this.specHash = specHash; }
    public String getErrorClass() { return errorClass; }
    public void setErrorClass(String errorClass) { this.errorClass = errorClass; }
    public java.time.OffsetDateTime getNextRetryAt() { return nextRetryAt; }
    public void setNextRetryAt(java.time.OffsetDateTime nextRetryAt) { this.nextRetryAt = nextRetryAt; }
    public Integer getVersion() { return version; }
    public void setVersion(Integer version) { this.version = version; }

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Long getSpecId() { return specId; }
    public void setSpecId(Long specId) { this.specId = specId; }
    public String getSpecJson() { return specJson; }
    public void setSpecJson(String specJson) { this.specJson = specJson; }
    public BuildStatus getStatus() { return status; }
    public void setStatus(BuildStatus status) { this.status = status; }
    public String getNodeId() { return nodeId; }
    public String getBuilderName() { return builderName; }
    public String getBuilderHost() { return builderHost; }
    public void setBuilderHost(String builderHost) { this.builderHost = builderHost; }
    public void setBuilderName(String builderName) { this.builderName = builderName; }
    public void setNodeId(String nodeId) { this.nodeId = nodeId; }
    public Integer getProgress() { return progress; }
    public void setProgress(Integer progress) { this.progress = progress; }
    public String getPhase() { return phase; }
    public void setPhase(String phase) { this.phase = phase; }
    public String getImageRepository() { return imageRepository; }
    public void setImageRepository(String imageRepository) { this.imageRepository = imageRepository; }
    public String getImageDigest() { return imageDigest; }
    public void setImageDigest(String imageDigest) { this.imageDigest = imageDigest; }
    public Long getImageSizeBytes() { return imageSizeBytes; }
    public void setImageSizeBytes(Long imageSizeBytes) { this.imageSizeBytes = imageSizeBytes; }
    public String getErrorCode() { return errorCode; }
    public void setErrorCode(String errorCode) { this.errorCode = errorCode; }
    public String getErrorMessage() { return errorMessage; }
    public void setErrorMessage(String errorMessage) { this.errorMessage = errorMessage; }
    public Integer getRetryCount() { return retryCount; }
    public void setRetryCount(Integer retryCount) { this.retryCount = retryCount; }
    public Integer getMaxRetries() { return maxRetries; }
    public void setMaxRetries(Integer maxRetries) { this.maxRetries = maxRetries; }
    public OffsetDateTime getSubmittedAt() { return submittedAt; }
    public void setSubmittedAt(OffsetDateTime submittedAt) { this.submittedAt = submittedAt; }
    public OffsetDateTime getStartedAt() { return startedAt; }
    public void setStartedAt(OffsetDateTime startedAt) { this.startedAt = startedAt; }
    public OffsetDateTime getFinishedAt() { return finishedAt; }
    public void setFinishedAt(OffsetDateTime finishedAt) { this.finishedAt = finishedAt; }
    public OffsetDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(OffsetDateTime createdAt) { this.createdAt = createdAt; }
    public OffsetDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(OffsetDateTime updatedAt) { this.updatedAt = updatedAt; }
}
