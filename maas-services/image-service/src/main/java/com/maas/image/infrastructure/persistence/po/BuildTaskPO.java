/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.image.infrastructure.persistence.po;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;

import java.time.OffsetDateTime;

/** 构建任务 PO。 */
@TableName("build_task")
public class BuildTaskPO {
    @TableId(type = IdType.ASSIGN_ID)
    private Long id;
    private Long tenantId;
    private Long specId;
    private String specJson;
    private String status;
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
    private OffsetDateTime heartbeatDeadline;
    private OffsetDateTime phaseStartedAt;
    private String specHash;
    private String reason;
    private String dependencyDigests;
    private String outputRepository;
    private String dockerfile;
    private String source;
    private String actor;
    private String errorClass;
    private OffsetDateTime nextRetryAt;
    private Long createdBy;
    private Long updatedBy;
    @TableLogic
    private Integer deleted;
    private Integer version;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Long getTenantId() { return tenantId; }
    public void setTenantId(Long tenantId) { this.tenantId = tenantId; }
    public Long getSpecId() { return specId; }
    public void setSpecId(Long specId) { this.specId = specId; }
    public String getSpecJson() { return specJson; }
    public void setSpecJson(String specJson) { this.specJson = specJson; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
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
    public Long getCreatedBy() { return createdBy; }
    public void setCreatedBy(Long createdBy) { this.createdBy = createdBy; }
    public Long getUpdatedBy() { return updatedBy; }
    public void setUpdatedBy(Long updatedBy) { this.updatedBy = updatedBy; }
    public Integer getDeleted() { return deleted; }
    public void setDeleted(Integer deleted) { this.deleted = deleted; }
    public OffsetDateTime getHeartbeatDeadline() { return heartbeatDeadline; }
    public void setHeartbeatDeadline(OffsetDateTime heartbeatDeadline) { this.heartbeatDeadline = heartbeatDeadline; }
    public String getSpecHash() { return specHash; }
    public String getReason() { return reason; }
    public void setReason(String reason) { this.reason = reason; }
    public String getDockerfile() { return dockerfile; }
    public void setDockerfile(String dockerfile) { this.dockerfile = dockerfile; }
    public String getSource() { return source; }
    public void setSource(String source) { this.source = source; }
    public String getActor() { return actor; }
    public void setActor(String actor) { this.actor = actor; }
    public String getOutputRepository() { return outputRepository; }
    public void setOutputRepository(String outputRepository) { this.outputRepository = outputRepository; }
    public String getDependencyDigests() { return dependencyDigests; }
    public void setDependencyDigests(String dependencyDigests) { this.dependencyDigests = dependencyDigests; }
    public void setSpecHash(String specHash) { this.specHash = specHash; }
    public String getErrorClass() { return errorClass; }
    public void setErrorClass(String errorClass) { this.errorClass = errorClass; }
    public OffsetDateTime getNextRetryAt() { return nextRetryAt; }
    public void setNextRetryAt(OffsetDateTime nextRetryAt) { this.nextRetryAt = nextRetryAt; }
    public OffsetDateTime getPhaseStartedAt() { return phaseStartedAt; }
    public void setPhaseStartedAt(OffsetDateTime phaseStartedAt) { this.phaseStartedAt = phaseStartedAt; }
    public Integer getVersion() { return version; }
    public void setVersion(Integer version) { this.version = version; }
}
