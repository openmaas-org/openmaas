/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.compress.domain.entity;

import com.maas.compress.domain.vo.CompressMethod;
import com.maas.compress.domain.vo.CompressStatus;
import com.maas.compress.domain.vo.TargetQuant;

import java.time.OffsetDateTime;

/**
 * 模型压缩任务聚合根。
 *
 * <p>分层：domain。承载压缩任务状态机与产物回写。</p>
 */
public class CompressionJob {

    private Long id;
    private String name;
    private Long sourceModelId;
    private Long sourceArtifactId;
    private CompressMethod method;
    private TargetQuant targetQuant;
    private Long calibrationDatasetId;
    private String configJson;
    private String resourceSpecJson;
    private String engineJobId;
    private Long outputArtifactId;
    private Long planId;
    private Long planRunId;
    private Long planStepRunId;
    private Integer progress;
    private CompressStatus status;
    private String errorMessage;
    private OffsetDateTime startedAt;
    private OffsetDateTime finishedAt;
    private OffsetDateTime createdAt;
    private OffsetDateTime updatedAt;

    /** 是否终态。 */
    public boolean isTerminal() {
        return status.isTerminal();
    }

    /** 进入排队。 */
    public void markQueued() {
        this.status = CompressStatus.QUEUED;
    }

    /** 进入运行。 */
    public void markRunning() {
        this.status = CompressStatus.RUNNING;
        this.startedAt = OffsetDateTime.now();
    }

    /** 标记成功并回写产物。 */
    public void markSucceeded(Long outputArtifactId) {
        this.status = CompressStatus.SUCCEEDED;
        this.outputArtifactId = outputArtifactId;
        this.progress = 100;
        this.finishedAt = OffsetDateTime.now();
    }

    /** 标记失败。 */
    public void markFailed(String errorMessage) {
        if (isTerminal()) {
            throw new IllegalStateException("job already terminal: " + status);
        }
        this.status = CompressStatus.FAILED;
        this.errorMessage = errorMessage;
        this.finishedAt = OffsetDateTime.now();
    }

    /** 取消。 */
    public void cancel() {
        if (isTerminal()) {
            throw new IllegalStateException("job already terminal: " + status);
        }
        this.status = CompressStatus.CANCELLED;
        this.finishedAt = OffsetDateTime.now();
    }

    /** 更新进度。 */
    public void updateProgress(Integer progress) {
        if (progress != null) {
            this.progress = Math.max(0, Math.min(progress, 100));
        }
    }

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public Long getSourceModelId() { return sourceModelId; }
    public void setSourceModelId(Long sourceModelId) { this.sourceModelId = sourceModelId; }
    public Long getSourceArtifactId() { return sourceArtifactId; }
    public void setSourceArtifactId(Long sourceArtifactId) { this.sourceArtifactId = sourceArtifactId; }
    public CompressMethod getMethod() { return method; }
    public void setMethod(CompressMethod method) { this.method = method; }
    public TargetQuant getTargetQuant() { return targetQuant; }
    public void setTargetQuant(TargetQuant targetQuant) { this.targetQuant = targetQuant; }
    public Long getCalibrationDatasetId() { return calibrationDatasetId; }
    public void setCalibrationDatasetId(Long calibrationDatasetId) { this.calibrationDatasetId = calibrationDatasetId; }
    public String getConfigJson() { return configJson; }
    public void setConfigJson(String configJson) { this.configJson = configJson; }
    public String getResourceSpecJson() { return resourceSpecJson; }
    public void setResourceSpecJson(String resourceSpecJson) { this.resourceSpecJson = resourceSpecJson; }
    public String getEngineJobId() { return engineJobId; }
    public void setEngineJobId(String engineJobId) { this.engineJobId = engineJobId; }
    public Long getOutputArtifactId() { return outputArtifactId; }
    public void setOutputArtifactId(Long outputArtifactId) { this.outputArtifactId = outputArtifactId; }
    public Long getPlanId() { return planId; }
    public void setPlanId(Long planId) { this.planId = planId; }
    public Long getPlanRunId() { return planRunId; }
    public void setPlanRunId(Long planRunId) { this.planRunId = planRunId; }
    public Long getPlanStepRunId() { return planStepRunId; }
    public void setPlanStepRunId(Long planStepRunId) { this.planStepRunId = planStepRunId; }
    public Integer getProgress() { return progress; }
    public void setProgress(Integer progress) { this.progress = progress; }
    public CompressStatus getStatus() { return status; }
    public void setStatus(CompressStatus status) { this.status = status; }
    public String getErrorMessage() { return errorMessage; }
    public void setErrorMessage(String errorMessage) { this.errorMessage = errorMessage; }
    public OffsetDateTime getStartedAt() { return startedAt; }
    public void setStartedAt(OffsetDateTime startedAt) { this.startedAt = startedAt; }
    public OffsetDateTime getFinishedAt() { return finishedAt; }
    public void setFinishedAt(OffsetDateTime finishedAt) { this.finishedAt = finishedAt; }
    public OffsetDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(OffsetDateTime createdAt) { this.createdAt = createdAt; }
    public OffsetDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(OffsetDateTime updatedAt) { this.updatedAt = updatedAt; }
}
