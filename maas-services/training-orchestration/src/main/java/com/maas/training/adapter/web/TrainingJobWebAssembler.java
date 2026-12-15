/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.training.adapter.web;

import com.maas.training.adapter.web.dto.TrainingJobResponse;
import com.maas.training.domain.entity.TrainingJob;

/**
 * Web 层装配器：领域对象 → 响应 DTO。
 *
 * <p>分层：adapter/web。</p>
 */
public final class TrainingJobWebAssembler {

    private static final com.fasterxml.jackson.databind.ObjectMapper MAPPER =
            new com.fasterxml.jackson.databind.ObjectMapper();

    private TrainingJobWebAssembler() {
    }

    /** tags_json → 标签列表（解析失败返回空列表）。 */
    private static java.util.List<String> tags(String tagsJson) {
        if (tagsJson == null || tagsJson.isBlank()) {
            return java.util.List.of();
        }
        try {
            return MAPPER.readValue(tagsJson,
                    MAPPER.getTypeFactory().constructCollectionType(java.util.List.class, String.class));
        } catch (Exception ex) {  // noqa: BLE001
            return java.util.List.of();
        }
    }

    /**
     * 训练任务 → 响应。
     *
     * @param job      任务
     * @param tenantId 当前请求租户 ID
     * @return 响应 DTO
     */
    public static TrainingJobResponse toResponse(TrainingJob job, long tenantId) {
        return new TrainingJobResponse(
                job.getId(), tenantId, job.getName(), job.getBaseModelId(), job.getDatasetId(),
                job.getMethod() == null ? null : job.getMethod().wire(),
                job.getConfigJson(), job.getPriority(), job.getResourcePool(), job.getGpuType(),
                job.getGpuCount(), job.getNodeCount(), job.getEngineJobId(), job.getOutputArtifactId(),
                job.getProgress(), job.getMetricsJson(),
                job.getMode(), job.getContainerized(), job.getTrainerId(), job.getTargetNodeId(), job.getRetryCount(),
                job.getMaxRetries(), job.getAutoRetry(), job.getCheckpointPath(), job.getHeartbeatSeconds(), job.getPrecision(),
                job.getBackend(),
                job.getStatus() == null ? null : job.getStatus().wire(),
                job.getErrorMessage(), job.getSubmittedAt(), job.getStartedAt(), job.getFinishedAt(),
                job.getCreatedAt(), job.getUpdatedAt(),
                job.getDescription(), tags(job.getTagsJson()), job.getBaseModelVariant(),
                job.getValidationDatasetId(), job.getTestDatasetId(),
                job.getOutputName(), job.getOutputPath(),
                job.getTrainSubsetId(), job.getValidationSubsetId(), job.getTestSubsetId(),
                job.getTrainSplit(), job.getValidationSplit(), job.getTestSplit(),
                job.getRuntimeImage());
    }
}
