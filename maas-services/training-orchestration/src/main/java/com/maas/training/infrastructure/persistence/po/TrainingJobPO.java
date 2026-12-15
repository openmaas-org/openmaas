/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.training.infrastructure.persistence.po;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.annotation.Version;

import java.time.OffsetDateTime;

/**
 * 训练任务持久化对象（training_job）。
 *
 * <p>分层：infrastructure。config_json/metrics_json 以字符串承载 JSONB。</p>
 */
@TableName("training_job")
public class TrainingJobPO {

    @TableId(type = IdType.ASSIGN_ID)
    private Long id;

    /** 租户 ID：插入时由租户拦截器自动注入。 */
    private Long tenantId;

    private String name;
    private Long baseModelId;
    private Long datasetId;
    private String method;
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
    private String status;
    private String errorMessage;
    private OffsetDateTime submittedAt;
    private OffsetDateTime startedAt;
    private OffsetDateTime finishedAt;

    @TableField(fill = FieldFill.INSERT)
    private OffsetDateTime createdAt;

    @TableField(fill = FieldFill.INSERT_UPDATE)
    private OffsetDateTime updatedAt;

    private Long createdBy;
    private Long updatedBy;

    @TableLogic
    private Integer deleted;

    @Version
    private Integer version;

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

    public String getMethod() {
        return method;
    }

    public void setMethod(String method) {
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

    public void setMetricsJson(String metricsJson) {
        this.metricsJson = metricsJson;
    }

    public Integer getRetryCount() { return retryCount; }
    public void setRetryCount(Integer retryCount) { this.retryCount = retryCount; }
    public Integer getMaxRetries() { return maxRetries; }
    public void setMaxRetries(Integer maxRetries) { this.maxRetries = maxRetries; }
    public Boolean getAutoRetry() { return autoRetry; }
    public void setAutoRetry(Boolean autoRetry) { this.autoRetry = autoRetry; }
    public String getCheckpointPath() { return checkpointPath; }
    public void setCheckpointPath(String checkpointPath) { this.checkpointPath = checkpointPath; }
    public String getPauseMode() { return pauseMode; }
    public void setPauseMode(String pauseMode) { this.pauseMode = pauseMode; }
    public Integer getHeartbeatSeconds() { return heartbeatSeconds; }
    public void setHeartbeatSeconds(Integer heartbeatSeconds) { this.heartbeatSeconds = heartbeatSeconds; }
    public OffsetDateTime getHeartbeatDeadline() { return heartbeatDeadline; }
    public void setHeartbeatDeadline(OffsetDateTime heartbeatDeadline) { this.heartbeatDeadline = heartbeatDeadline; }
    public String getRuntimeImage() { return runtimeImage; }
    public void setRuntimeImage(String runtimeImage) { this.runtimeImage = runtimeImage; }
    public String getImageOverride() { return imageOverride; }
    public void setImageOverride(String imageOverride) { this.imageOverride = imageOverride; }
    public String getTargetNodeId() { return targetNodeId; }
    public void setTargetNodeId(String targetNodeId) { this.targetNodeId = targetNodeId; }
    public String getTrainerId() { return trainerId; }
    public void setTrainerId(String trainerId) { this.trainerId = trainerId; }
    public Boolean getContainerized() { return containerized; }
    public void setContainerized(Boolean containerized) { this.containerized = containerized; }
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

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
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

    public Integer getVersion() {
        return version;
    }

    public void setVersion(Integer version) {
        this.version = version;
    }

    private String description;
    private String tagsJson;
    private String baseModelVariant;
    private Long validationDatasetId;
    private Long testDatasetId;
    private String trainSplit;
    private String validationSplit;
    private String testSplit;
    private Long trainSubsetId;
    private Long validationSubsetId;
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
