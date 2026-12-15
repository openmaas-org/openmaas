/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.training.infrastructure.persistence.converter;

import com.maas.common.core.enums.WireEnums;

import com.maas.training.domain.entity.TrainingJob;
import com.maas.training.domain.vo.JobStatus;
import com.maas.training.domain.vo.TrainingMethod;
import com.maas.training.infrastructure.persistence.po.TrainingJobPO;

/**
 * 训练任务领域对象与持久化对象互转。
 *
 * <p>分层：infrastructure。</p>
 */
public final class TrainingJobConverter {

    private TrainingJobConverter() {
    }

    /**
     * PO → 领域对象。
     *
     * @param po 持久化对象
     * @return 领域对象，po 为 null 时返回 null
     */
    public static TrainingJob toDomain(TrainingJobPO po) {
        if (po == null) {
            return null;
        }
        TrainingJob job = new TrainingJob();
        job.setId(po.getId());
        job.setTenantId(po.getTenantId());
        job.setName(po.getName());
        job.setBaseModelId(po.getBaseModelId());
        job.setDatasetId(po.getDatasetId());
        job.setMethod(po.getMethod() == null ? null : WireEnums.safe(() -> TrainingMethod.fromWire(po.getMethod())));
        job.setConfigJson(po.getConfigJson());
        job.setPriority(po.getPriority());
        job.setResourcePool(po.getResourcePool());
        job.setGpuType(po.getGpuType());
        job.setGpuCount(po.getGpuCount());
        job.setNodeCount(po.getNodeCount());
        job.setEngineJobId(po.getEngineJobId());
        job.setOutputArtifactId(po.getOutputArtifactId());
        job.setProgress(po.getProgress());
        job.setMetricsJson(po.getMetricsJson());
        job.setMode(po.getMode());
        job.setContainerized(po.getContainerized());
        job.setTrainerId(po.getTrainerId());
        job.setTargetNodeId(po.getTargetNodeId());
        job.setRuntimeImage(po.getRuntimeImage());
        job.setImageOverride(po.getImageOverride());
        job.setRetryCount(po.getRetryCount());
        job.setMaxRetries(po.getMaxRetries());
        job.setAutoRetry(po.getAutoRetry());
        job.setCheckpointPath(po.getCheckpointPath());
        job.setPauseMode(po.getPauseMode());
        job.setHeartbeatDeadline(po.getHeartbeatDeadline());
        job.setHeartbeatSeconds(po.getHeartbeatSeconds());
        job.setPrecision(po.getPrecision());
        job.setBackend(po.getBackend());
        job.setStatus(po.getStatus() == null ? null : WireEnums.safe(() -> JobStatus.fromWire(po.getStatus())));
        job.setErrorMessage(po.getErrorMessage());
        job.setSubmittedAt(po.getSubmittedAt());
        job.setStartedAt(po.getStartedAt());
        job.setFinishedAt(po.getFinishedAt());
        job.setCreatedAt(po.getCreatedAt());
        job.setUpdatedAt(po.getUpdatedAt());
        job.setDescription(po.getDescription());
        job.setTagsJson(po.getTagsJson());
        job.setBaseModelVariant(po.getBaseModelVariant());
        job.setValidationDatasetId(po.getValidationDatasetId());
        job.setTestDatasetId(po.getTestDatasetId());
        job.setTrainSubsetId(po.getTrainSubsetId());
        job.setValidationSubsetId(po.getValidationSubsetId());
        job.setTestSubsetId(po.getTestSubsetId());
        job.setTrainSplit(po.getTrainSplit());
        job.setValidationSplit(po.getValidationSplit());
        job.setTestSplit(po.getTestSplit());
        job.setOutputName(po.getOutputName());
        job.setOutputPath(po.getOutputPath());
        return job;
    }

    /**
     * 领域对象 → PO（不填充 createdAt/updatedAt）。
     *
     * @param job 领域对象
     * @return 持久化对象
     */
    public static TrainingJobPO toPO(TrainingJob job) {
        TrainingJobPO po = new TrainingJobPO();
        po.setId(job.getId());
        po.setName(job.getName());
        po.setBaseModelId(job.getBaseModelId());
        po.setDatasetId(job.getDatasetId());
        po.setMethod(job.getMethod() == null ? null : job.getMethod().wire());
        po.setConfigJson(job.getConfigJson());
        po.setPriority(job.getPriority());
        po.setResourcePool(job.getResourcePool());
        po.setGpuType(job.getGpuType());
        po.setGpuCount(job.getGpuCount());
        po.setNodeCount(job.getNodeCount());
        po.setEngineJobId(job.getEngineJobId());
        po.setOutputArtifactId(job.getOutputArtifactId());
        po.setProgress(job.getProgress());
        po.setMetricsJson(job.getMetricsJson());
        po.setMode(job.getMode());
        po.setContainerized(job.getContainerized());
        po.setTrainerId(job.getTrainerId());
        po.setTargetNodeId(job.getTargetNodeId());
        po.setRuntimeImage(job.getRuntimeImage());
        po.setImageOverride(job.getImageOverride());
        po.setRetryCount(job.getRetryCount());
        po.setMaxRetries(job.getMaxRetries());
        po.setAutoRetry(job.getAutoRetry());
        po.setCheckpointPath(job.getCheckpointPath());
        po.setPauseMode(job.getPauseMode());
        po.setHeartbeatDeadline(job.getHeartbeatDeadline());
        po.setHeartbeatSeconds(job.getHeartbeatSeconds());
        po.setPrecision(job.getPrecision());
        po.setBackend(job.getBackend());
        po.setStatus(job.getStatus() == null ? null : job.getStatus().wire());
        po.setErrorMessage(job.getErrorMessage());
        po.setSubmittedAt(job.getSubmittedAt());
        po.setStartedAt(job.getStartedAt());
        po.setFinishedAt(job.getFinishedAt());
        po.setDescription(job.getDescription());
        po.setTagsJson(job.getTagsJson());
        po.setBaseModelVariant(job.getBaseModelVariant());
        po.setValidationDatasetId(job.getValidationDatasetId());
        po.setTestDatasetId(job.getTestDatasetId());
        po.setTrainSubsetId(job.getTrainSubsetId());
        po.setValidationSubsetId(job.getValidationSubsetId());
        po.setTestSubsetId(job.getTestSubsetId());
        po.setTrainSplit(job.getTrainSplit());
        po.setValidationSplit(job.getValidationSplit());
        po.setTestSplit(job.getTestSplit());
        po.setOutputName(job.getOutputName());
        po.setOutputPath(job.getOutputPath());
        return po;
    }
}
