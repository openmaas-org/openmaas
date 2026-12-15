/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.serving.infrastructure.persistence.po;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import java.time.OffsetDateTime;

/**
 * 图像生成任务持久化对象（imagegen_task）。
 *
 * <p>分层：infrastructure。</p>
 */
@TableName("imagegen_task")
public class ImageGenTaskPO {

    @TableId(type = IdType.ASSIGN_ID)
    private Long id;
    private Long tenantId;
    private String idempotencyKey;
    private String status;
    private Integer priority;
    private String modelId;
    private Long baseModelId;
    private Long variantId;
    private Long adapterArtifactId;
    private String baseModelUri;
    private String baseDigest;
    private String adapterUri;
    private String adapterDigest;
    private String prompt;
    private String negativePrompt;
    private Integer width;
    private Integer height;
    private Integer steps;
    private Double cfg;
    private Long seed;
    private String scheduler;
    private String createdBy;
    private String createdByName;
    private Integer attempts;
    private Integer maxAttempts;
    private OffsetDateTime leaseUntil;
    private String workerId;
    private String workerBootId;
    private String leaseToken;
    private Integer recoveryCount;
    private Integer recoveryPriority;
    private String errorCode;
    private String errorMessage;
    private String outputBucket;
    private String outputKey;
    private Integer progress;
    private String phase;
    private Integer currentStep;
    private Integer totalSteps;
    private Integer etaSeconds;
    private Boolean snapshotEnabled;
    private Integer snapshotIntervalSteps;
    private Integer snapshotMaxCount;
    private Integer snapshotCount;
    private Long latestSnapshotId;
    private Integer latestSnapshotStep;
    private String latestSnapshotKey;
    private OffsetDateTime cancelRequestedAt;
    private OffsetDateTime hiddenAt;
    private String hiddenBy;
    private Boolean favorite;
    private Long retryOfTaskId;

    @TableField(fill = FieldFill.INSERT)
    private OffsetDateTime createdAt;

    @TableField(fill = FieldFill.INSERT_UPDATE)
    private OffsetDateTime updatedAt;

    private OffsetDateTime startedAt;
    private OffsetDateTime finishedAt;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Long getTenantId() { return tenantId; }
    public void setTenantId(Long tenantId) { this.tenantId = tenantId; }
    public String getIdempotencyKey() { return idempotencyKey; }
    public void setIdempotencyKey(String idempotencyKey) { this.idempotencyKey = idempotencyKey; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public Integer getPriority() { return priority; }
    public void setPriority(Integer priority) { this.priority = priority; }
    public String getModelId() { return modelId; }
    public void setModelId(String modelId) { this.modelId = modelId; }
    public Long getBaseModelId() { return baseModelId; }
    public void setBaseModelId(Long baseModelId) { this.baseModelId = baseModelId; }
    public Long getVariantId() { return variantId; }
    public void setVariantId(Long variantId) { this.variantId = variantId; }
    public Long getAdapterArtifactId() { return adapterArtifactId; }
    public void setAdapterArtifactId(Long adapterArtifactId) { this.adapterArtifactId = adapterArtifactId; }
    public String getBaseModelUri() { return baseModelUri; }
    public void setBaseModelUri(String baseModelUri) { this.baseModelUri = baseModelUri; }
    public String getBaseDigest() { return baseDigest; }
    public void setBaseDigest(String baseDigest) { this.baseDigest = baseDigest; }
    public String getAdapterUri() { return adapterUri; }
    public void setAdapterUri(String adapterUri) { this.adapterUri = adapterUri; }
    public String getAdapterDigest() { return adapterDigest; }
    public void setAdapterDigest(String adapterDigest) { this.adapterDigest = adapterDigest; }
    public String getPrompt() { return prompt; }
    public void setPrompt(String prompt) { this.prompt = prompt; }
    public String getNegativePrompt() { return negativePrompt; }
    public void setNegativePrompt(String negativePrompt) { this.negativePrompt = negativePrompt; }
    public Integer getWidth() { return width; }
    public void setWidth(Integer width) { this.width = width; }
    public Integer getHeight() { return height; }
    public void setHeight(Integer height) { this.height = height; }
    public Integer getSteps() { return steps; }
    public void setSteps(Integer steps) { this.steps = steps; }
    public Double getCfg() { return cfg; }
    public void setCfg(Double cfg) { this.cfg = cfg; }
    public Long getSeed() { return seed; }
    public void setSeed(Long seed) { this.seed = seed; }
    public String getScheduler() { return scheduler; }
    public void setScheduler(String scheduler) { this.scheduler = scheduler; }
    public String getCreatedBy() { return createdBy; }
    public void setCreatedBy(String createdBy) { this.createdBy = createdBy; }
    public String getCreatedByName() { return createdByName; }
    public void setCreatedByName(String createdByName) { this.createdByName = createdByName; }
    public Integer getAttempts() { return attempts; }
    public void setAttempts(Integer attempts) { this.attempts = attempts; }
    public Integer getMaxAttempts() { return maxAttempts; }
    public void setMaxAttempts(Integer maxAttempts) { this.maxAttempts = maxAttempts; }
    public OffsetDateTime getLeaseUntil() { return leaseUntil; }
    public void setLeaseUntil(OffsetDateTime leaseUntil) { this.leaseUntil = leaseUntil; }
    public String getWorkerId() { return workerId; }
    public void setWorkerId(String workerId) { this.workerId = workerId; }
    public String getWorkerBootId() { return workerBootId; }
    public void setWorkerBootId(String workerBootId) { this.workerBootId = workerBootId; }
    public String getLeaseToken() { return leaseToken; }
    public void setLeaseToken(String leaseToken) { this.leaseToken = leaseToken; }
    public Integer getRecoveryCount() { return recoveryCount; }
    public void setRecoveryCount(Integer recoveryCount) { this.recoveryCount = recoveryCount; }
    public Integer getRecoveryPriority() { return recoveryPriority; }
    public void setRecoveryPriority(Integer recoveryPriority) { this.recoveryPriority = recoveryPriority; }
    public String getErrorCode() { return errorCode; }
    public void setErrorCode(String errorCode) { this.errorCode = errorCode; }
    public String getErrorMessage() { return errorMessage; }
    public void setErrorMessage(String errorMessage) { this.errorMessage = errorMessage; }
    public String getOutputBucket() { return outputBucket; }
    public void setOutputBucket(String outputBucket) { this.outputBucket = outputBucket; }
    public String getOutputKey() { return outputKey; }
    public void setOutputKey(String outputKey) { this.outputKey = outputKey; }
    public Integer getProgress() { return progress; }
    public void setProgress(Integer progress) { this.progress = progress; }
    public String getPhase() { return phase; }
    public void setPhase(String phase) { this.phase = phase; }
    public Integer getCurrentStep() { return currentStep; }
    public void setCurrentStep(Integer currentStep) { this.currentStep = currentStep; }
    public Integer getTotalSteps() { return totalSteps; }
    public void setTotalSteps(Integer totalSteps) { this.totalSteps = totalSteps; }
    public Integer getEtaSeconds() { return etaSeconds; }
    public void setEtaSeconds(Integer etaSeconds) { this.etaSeconds = etaSeconds; }
    public Boolean getSnapshotEnabled() { return snapshotEnabled; }
    public void setSnapshotEnabled(Boolean snapshotEnabled) { this.snapshotEnabled = snapshotEnabled; }
    public Integer getSnapshotIntervalSteps() { return snapshotIntervalSteps; }
    public void setSnapshotIntervalSteps(Integer snapshotIntervalSteps) { this.snapshotIntervalSteps = snapshotIntervalSteps; }
    public Integer getSnapshotMaxCount() { return snapshotMaxCount; }
    public void setSnapshotMaxCount(Integer snapshotMaxCount) { this.snapshotMaxCount = snapshotMaxCount; }
    public Integer getSnapshotCount() { return snapshotCount; }
    public void setSnapshotCount(Integer snapshotCount) { this.snapshotCount = snapshotCount; }
    public Long getLatestSnapshotId() { return latestSnapshotId; }
    public void setLatestSnapshotId(Long latestSnapshotId) { this.latestSnapshotId = latestSnapshotId; }
    public Integer getLatestSnapshotStep() { return latestSnapshotStep; }
    public void setLatestSnapshotStep(Integer latestSnapshotStep) { this.latestSnapshotStep = latestSnapshotStep; }
    public String getLatestSnapshotKey() { return latestSnapshotKey; }
    public void setLatestSnapshotKey(String latestSnapshotKey) { this.latestSnapshotKey = latestSnapshotKey; }
    public OffsetDateTime getCancelRequestedAt() { return cancelRequestedAt; }
    public void setCancelRequestedAt(OffsetDateTime cancelRequestedAt) { this.cancelRequestedAt = cancelRequestedAt; }
    public OffsetDateTime getHiddenAt() { return hiddenAt; }
    public void setHiddenAt(OffsetDateTime hiddenAt) { this.hiddenAt = hiddenAt; }
    public String getHiddenBy() { return hiddenBy; }
    public void setHiddenBy(String hiddenBy) { this.hiddenBy = hiddenBy; }
    public Boolean getFavorite() { return favorite; }
    public void setFavorite(Boolean favorite) { this.favorite = favorite; }
    public Long getRetryOfTaskId() { return retryOfTaskId; }
    public void setRetryOfTaskId(Long retryOfTaskId) { this.retryOfTaskId = retryOfTaskId; }
    public OffsetDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(OffsetDateTime createdAt) { this.createdAt = createdAt; }
    public OffsetDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(OffsetDateTime updatedAt) { this.updatedAt = updatedAt; }
    public OffsetDateTime getStartedAt() { return startedAt; }
    public void setStartedAt(OffsetDateTime startedAt) { this.startedAt = startedAt; }
    public OffsetDateTime getFinishedAt() { return finishedAt; }
    public void setFinishedAt(OffsetDateTime finishedAt) { this.finishedAt = finishedAt; }
}
