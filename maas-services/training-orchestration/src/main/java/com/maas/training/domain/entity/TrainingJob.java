/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.training.domain.entity;

import com.maas.training.domain.vo.JobStatus;
import com.maas.training.domain.vo.TrainingMethod;

import com.maas.training.domain.statemachine.TrainingJobStateMachine;

import java.time.OffsetDateTime;

/**
 * 训练任务聚合根。
 *
 * <p>分层：domain。承载训练任务元信息与状态机，是训练状态的事实来源。</p>
 */
public class TrainingJob {

    private Long id;
    /** 租户 ID（由持久化层填充，用于输出路径/GC 等）。 */
    private Long tenantId;
    private String name;
    private Long baseModelId;
    private Long datasetId;
    private TrainingMethod method;
    private String configJson;
    private Integer priority;
    private String resourcePool;
    private String gpuType;
    private Integer gpuCount;
    private Integer nodeCount;
    private String engineJobId;
    private Long outputArtifactId;
    private Integer progress;
    private String metricsJson;
    private String mode;
    private Boolean containerized;
    private String trainerId;
    private String targetNodeId;
    private String runtimeImage;
    private String imageOverride;
    private Integer retryCount;
    private Integer maxRetries;
    private Boolean autoRetry;
    private String checkpointPath;
    private String pauseMode;
    private OffsetDateTime heartbeatDeadline;
    private Integer heartbeatSeconds;
    private String precision;
    private String backend;
    private JobStatus status;
    private String errorMessage;
    private OffsetDateTime submittedAt;
    private OffsetDateTime startedAt;
    private OffsetDateTime finishedAt;
    private OffsetDateTime createdAt;
    private OffsetDateTime updatedAt;

    /** 是否终态。 */
    public boolean isTerminal() {
        return status.isTerminal();
    }

    /** 进入排队（幂等：已排队 no-op）。 */
    public void markQueued() {
        if (status == JobStatus.QUEUED) {
            return;
        }
        TrainingJobStateMachine.assertTransition(status, JobStatus.QUEUED);
        this.status = JobStatus.QUEUED;
    }

    /** 进入运行并记录开始时间（幂等：已运行 no-op）。 */
    public void markRunning() {
        if (status == JobStatus.RUNNING) {
            return;
        }
        TrainingJobStateMachine.assertTransition(status, JobStatus.RUNNING);
        this.status = JobStatus.RUNNING;
        this.startedAt = OffsetDateTime.now();
    }

    /**
     * 记录运行时上报的执行模式/精度与指标快照。
     *
     * @param mode        运行模式（dry-run/cpu/rocm-gpu/cuda-gpu），可空
     * @param precision   精度（bf16/fp16/fp32），可空
     * @param metricsJson 指标 JSON，可空
     */
    public void applyRuntimeInfo(String mode, String precision, String metricsJson) {
        this.mode = mode;
        this.precision = precision;
        this.metricsJson = metricsJson;
    }

    /**
     * 暂停（运行时优雅停止并释放显存；非终态，可从检查点续跑）。
     */
    public void markPaused() {
        if (status == JobStatus.PAUSED) {
            return;
        }
        TrainingJobStateMachine.assertTransition(status, JobStatus.PAUSED);
        this.status = JobStatus.PAUSED;
    }

    /**
     * 标记成功并回写产物。
     *
     * @param outputArtifactId 产物 ID，可空
     */
    public void markSucceeded(Long outputArtifactId) {
        if (status == JobStatus.SUCCEEDED) {
            return;
        }
        TrainingJobStateMachine.assertTransition(status, JobStatus.SUCCEEDED);
        this.status = JobStatus.SUCCEEDED;
        this.outputArtifactId = outputArtifactId;
        this.progress = 100;
        this.finishedAt = OffsetDateTime.now();
    }

    /**
     * 标记失败。
     *
     * @param errorMessage 失败原因
     */
    public void markFailed(String errorMessage) {
        if (status == JobStatus.FAILED) {
            this.errorMessage = errorMessage;   // 幂等：重复失败仅刷新原因
            return;
        }
        TrainingJobStateMachine.assertTransition(status, JobStatus.FAILED);
        this.status = JobStatus.FAILED;
        this.errorMessage = errorMessage;
        this.finishedAt = OffsetDateTime.now();
    }

    /** 是否仍可自动重试。 */
    public boolean canRetry() {
        int used = retryCount == null ? 0 : retryCount;
        int max = maxRetries == null ? 3 : maxRetries;
        return used < max;
    }

    /** 重试：FAILED→QUEUED，计数 +1，清空失败信息与时间（ADR-0009 P2）。 */
    public void beginRetry() {
        TrainingJobStateMachine.assertTransition(status, JobStatus.QUEUED);
        this.retryCount = (retryCount == null ? 0 : retryCount) + 1;
        this.status = JobStatus.QUEUED;
        this.errorMessage = null;
        this.finishedAt = null;
        this.startedAt = null;
        this.progress = 0;
    }

    /** 放弃：FAILED→ABANDONED（重试耗尽或人工放弃，终态）。 */
    public void markAbandoned(String reason) {
        TrainingJobStateMachine.assertTransition(status, JobStatus.ABANDONED);
        this.status = JobStatus.ABANDONED;
        this.errorMessage = reason;
        this.finishedAt = OffsetDateTime.now();
    }

    /** 续跑：PAUSED→QUEUED（保留重试计数；ADR-0009 P3）。 */
    public void resume() {
        TrainingJobStateMachine.assertTransition(status, JobStatus.QUEUED);
        this.status = JobStatus.QUEUED;
        this.finishedAt = null;
        this.startedAt = null;
        this.progress = 0;
    }

    /** 人工复活：ABANDONED→QUEUED，重置重试计数与失败信息（ADR-0009 P2）。 */
    public void revive() {
        TrainingJobStateMachine.assertTransition(status, JobStatus.QUEUED);
        this.retryCount = 0;
        this.status = JobStatus.QUEUED;
        this.errorMessage = null;
        this.finishedAt = null;
        this.startedAt = null;
        this.progress = 0;
    }

    /** 取消（仅非终态）。 */
    public void cancel() {
        if (status == JobStatus.CANCELLED) {
            return;
        }
        TrainingJobStateMachine.assertTransition(status, JobStatus.CANCELLED);
        this.status = JobStatus.CANCELLED;
        this.finishedAt = OffsetDateTime.now();
    }

    /**
     * 更新进度（由 WS 上报）。
     *
     * @param progress 0-100
     */
    public void updateProgress(Integer progress) {
        if (progress != null) {
            this.progress = Math.max(0, Math.min(progress, 100));
        }
    }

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

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public Long getBaseModelId() {
        return baseModelId;
    }

    public void setBaseModelId(Long baseModelId) {
        this.baseModelId = baseModelId;
    }

    public Long getDatasetId() {
        return datasetId;
    }

    public void setDatasetId(Long datasetId) {
        this.datasetId = datasetId;
    }

    public TrainingMethod getMethod() {
        return method;
    }

    public void setMethod(TrainingMethod method) {
        this.method = method;
    }

    public String getConfigJson() {
        return configJson;
    }

    public void setConfigJson(String configJson) {
        this.configJson = configJson;
    }

    public Integer getPriority() {
        return priority;
    }

    public void setPriority(Integer priority) {
        this.priority = priority;
    }

    public String getResourcePool() {
        return resourcePool;
    }

    public void setResourcePool(String resourcePool) {
        this.resourcePool = resourcePool;
    }

    public String getGpuType() {
        return gpuType;
    }

    public void setGpuType(String gpuType) {
        this.gpuType = gpuType;
    }

    public Integer getGpuCount() {
        return gpuCount;
    }

    public void setGpuCount(Integer gpuCount) {
        this.gpuCount = gpuCount;
    }

    public Integer getNodeCount() {
        return nodeCount;
    }

    public void setNodeCount(Integer nodeCount) {
        this.nodeCount = nodeCount;
    }

    public String getEngineJobId() {
        return engineJobId;
    }

    public void setEngineJobId(String engineJobId) {
        this.engineJobId = engineJobId;
    }

    public Long getOutputArtifactId() {
        return outputArtifactId;
    }

    public void setOutputArtifactId(Long outputArtifactId) {
        this.outputArtifactId = outputArtifactId;
    }

    public Integer getProgress() {
        return progress;
    }

    public void setProgress(Integer progress) {
        this.progress = progress;
    }

    public String getMetricsJson() {
        return metricsJson;
    }

    public Integer getRetryCount() {
        return retryCount;
    }

    public void setRetryCount(Integer retryCount) {
        this.retryCount = retryCount;
    }

    public Integer getMaxRetries() {
        return maxRetries;
    }

    public void setMaxRetries(Integer maxRetries) {
        this.maxRetries = maxRetries;
    }

    public Boolean getAutoRetry() {
        return autoRetry;
    }

    public void setAutoRetry(Boolean autoRetry) {
        this.autoRetry = autoRetry;
    }

    public String getCheckpointPath() {
        return checkpointPath;
    }

    public void setCheckpointPath(String checkpointPath) {
        this.checkpointPath = checkpointPath;
    }

    public String getPauseMode() {
        return pauseMode;
    }

    public void setPauseMode(String pauseMode) {
        this.pauseMode = pauseMode;
    }

    public Integer getHeartbeatSeconds() {
        return heartbeatSeconds;
    }

    public void setHeartbeatSeconds(Integer heartbeatSeconds) {
        this.heartbeatSeconds = heartbeatSeconds;
    }

    public OffsetDateTime getHeartbeatDeadline() {
        return heartbeatDeadline;
    }

    public void setHeartbeatDeadline(OffsetDateTime heartbeatDeadline) {
        this.heartbeatDeadline = heartbeatDeadline;
    }

    public String getRuntimeImage() {
        return runtimeImage;
    }

    public void setRuntimeImage(String runtimeImage) {
        this.runtimeImage = runtimeImage;
    }

    public String getImageOverride() {
        return imageOverride;
    }

    public void setImageOverride(String imageOverride) {
        this.imageOverride = imageOverride;
    }

    public String getTargetNodeId() {
        return targetNodeId;
    }

    public void setTargetNodeId(String targetNodeId) {
        this.targetNodeId = targetNodeId;
    }

    public String getTrainerId() {
        return trainerId;
    }

    public void setTrainerId(String trainerId) {
        this.trainerId = trainerId;
    }

    public Boolean getContainerized() {
        return containerized;
    }

    public void setContainerized(Boolean containerized) {
        this.containerized = containerized;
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

    public String getBackend() {
        return backend;
    }

    public void setBackend(String backend) {
        this.backend = backend;
    }

    public void setMetricsJson(String metricsJson) {
        this.metricsJson = metricsJson;
    }

    public JobStatus getStatus() {
        return status;
    }

    public void setStatus(JobStatus status) {
        this.status = status;
    }

    public String getErrorMessage() {
        return errorMessage;
    }

    public void setErrorMessage(String errorMessage) {
        this.errorMessage = errorMessage;
    }

    public OffsetDateTime getSubmittedAt() {
        return submittedAt;
    }

    public void setSubmittedAt(OffsetDateTime submittedAt) {
        this.submittedAt = submittedAt;
    }

    public OffsetDateTime getStartedAt() {
        return startedAt;
    }

    public void setStartedAt(OffsetDateTime startedAt) {
        this.startedAt = startedAt;
    }

    public OffsetDateTime getFinishedAt() {
        return finishedAt;
    }

    public void setFinishedAt(OffsetDateTime finishedAt) {
        this.finishedAt = finishedAt;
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

    private String description;
    private String tagsJson;
    private String baseModelVariant;
    private Long validationDatasetId;
    private Long testDatasetId;
    /** 训练 split，非空时使用 manifest 解析。 */
    private String trainSplit;
    /** 验证 split。 */
    private String validationSplit;
    /** 测试 split。 */
    private String testSplit;
    /** 训练集子集 ID（dataset_subset.id，可空=整份数据集）。 */
    private Long trainSubsetId;
    /** 验证集子集 ID（dataset_subset.id，可空）。 */
    private Long validationSubsetId;
    /** 测试集子集 ID（dataset_subset.id，可空）。 */
    private Long testSubsetId;
    private String outputName;
    private String outputPath;

    public String getDescription() {
        return description;
    }

    public void setDescription(String description) {
        this.description = description;
    }

    public String getTagsJson() {
        return tagsJson;
    }

    public void setTagsJson(String tagsJson) {
        this.tagsJson = tagsJson;
    }

    public String getBaseModelVariant() {
        return baseModelVariant;
    }

    public void setBaseModelVariant(String baseModelVariant) {
        this.baseModelVariant = baseModelVariant;
    }

    public Long getValidationDatasetId() {
        return validationDatasetId;
    }

    public void setValidationDatasetId(Long validationDatasetId) {
        this.validationDatasetId = validationDatasetId;
    }

    public Long getTestDatasetId() {
        return testDatasetId;
    }

    public void setTestDatasetId(Long testDatasetId) {
        this.testDatasetId = testDatasetId;
    }

    public String getTrainSplit() { return trainSplit; }
    public void setTrainSplit(String trainSplit) { this.trainSplit = trainSplit; }
    public String getValidationSplit() { return validationSplit; }
    public void setValidationSplit(String validationSplit) { this.validationSplit = validationSplit; }
    public String getTestSplit() { return testSplit; }
    public void setTestSplit(String testSplit) { this.testSplit = testSplit; }

    public Long getTrainSubsetId() {
        return trainSubsetId;
    }

    public void setTrainSubsetId(Long trainSubsetId) {
        this.trainSubsetId = trainSubsetId;
    }

    public Long getValidationSubsetId() {
        return validationSubsetId;
    }

    public void setValidationSubsetId(Long validationSubsetId) {
        this.validationSubsetId = validationSubsetId;
    }

    public Long getTestSubsetId() {
        return testSubsetId;
    }

    public void setTestSubsetId(Long testSubsetId) {
        this.testSubsetId = testSubsetId;
    }

    public String getOutputName() {
        return outputName;
    }

    public void setOutputName(String outputName) {
        this.outputName = outputName;
    }

    public String getOutputPath() {
        return outputPath;
    }

    public void setOutputPath(String outputPath) {
        this.outputPath = outputPath;
    }


}
