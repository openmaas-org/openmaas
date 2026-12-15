/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.compress.app.handler;

import com.maas.common.runtime.ws.WsPayloads;
import com.maas.compress.app.service.CompressionPlanService;
import com.maas.compress.domain.entity.CompressionJob;
import com.maas.compress.domain.port.ArtifactRegistrar;
import com.maas.compress.domain.port.CatalogClient;
import com.maas.compress.domain.repository.CompressionJobRepository;
import com.maas.compress.domain.vo.ArtifactRegistration;
import com.maas.compress.domain.vo.CompressStatus;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * 处理 TASK_RESULT：成功则注册制品、任务 succeeded；取消则 cancelled。
 *
 * <p>分层：app。约定 status 仅 succeeded/cancelled；失败走 TASK_ERROR。
 * 成功时调用 artifact-service 注册 {@code quantized} 产物并回写 {@code output_artifact_id}。</p>
 */
@Component
public class TaskResultHandler {

    private static final Logger log = LoggerFactory.getLogger(TaskResultHandler.class);

    private final CompressionJobRepository jobRepository;
    private final ArtifactRegistrar artifactRegistrar;
    private final CompressionPlanService planService;
    private final CatalogClient catalogClient;

    public TaskResultHandler(CompressionJobRepository jobRepository,
                             ArtifactRegistrar artifactRegistrar,
                             CompressionPlanService planService,
                             CatalogClient catalogClient) {
        this.jobRepository = jobRepository;
        this.artifactRegistrar = artifactRegistrar;
        this.planService = planService;
        this.catalogClient = catalogClient;
    }

    /**
     * 处理任务终态结果。
     *
     * @param taskId  任务 ID
     * @param payload 结果负载
     */
    public void handle(String taskId, WsPayloads.TaskResult payload) {
        CompressionJob job = WsTaskSupport.load(jobRepository, taskId);
        if (job == null || job.isTerminal()) {
            log.warn("ignore TASK_RESULT for job {}", taskId);
            return;
        }
        if ("cancelled".equals(payload.status())) {
            job.cancel();
            jobRepository.update(job);
            planService.syncFromJob(job);
            return;
        }
        if (!"succeeded".equals(payload.status())) {
            job.markFailed("compressor returned status=" + payload.status());
            jobRepository.update(job);
            planService.syncFromJob(job);
            return;
        }
        if (job.getStatus() == CompressStatus.PENDING || job.getStatus() == CompressStatus.QUEUED) {
            job.markRunning();
        }
        boolean dryRun = payload.metrics() != null
                && payload.metrics().path("dryRun").asBoolean(false);
        long sizeBytes = payload.sizeBytes() == null ? 0 : payload.sizeBytes();
        if (!dryRun && sizeBytes <= 0) {
            job.markFailed("compressor produced empty output (sizeBytes=0)");
            jobRepository.update(job);
            planService.syncFromJob(job);
            log.warn("[HUB TASK RESULT] taskId={} status=succeeded but empty output; mark failed",
                    taskId);
            return;
        }
        Long artifactId = registerArtifact(job, payload);
        job.markSucceeded(artifactId);
        jobRepository.update(job);
        planService.syncFromJob(job);
        log.info("[HUB TASK RESULT] taskId={} status=succeeded artifactId={} state=running->succeeded",
                taskId, artifactId);
    }

    /** 注册产物到 artifact-service；失败不阻断任务成功（artifactId 置空）。 */
    private Long registerArtifact(CompressionJob job, WsPayloads.TaskResult payload) {
        try {
            boolean dryRun = payload.metrics() != null
                    && payload.metrics().path("dryRun").asBoolean(false);
            String format = payload.metrics() != null && payload.metrics().hasNonNull("format")
                    ? payload.metrics().path("format").asText()
                    : (dryRun ? "json" : "gguf");
            String artifactType = job.getMethod() == com.maas.compress.domain.vo.CompressMethod.PRUNE
                    ? "pruned" : "quantized";
            String suffix = job.getMethod() == com.maas.compress.domain.vo.CompressMethod.PRUNE
                    ? "-pruned" : "-quantized";
            Long baseModelId = job.getSourceModelId();
            if (baseModelId == null && job.getSourceArtifactId() != null) {
                try {
                    baseModelId = catalogClient.requireArtifact(job.getSourceArtifactId()).baseModelId();
                } catch (Exception ex) {
                    log.warn("failed to inherit base model from source artifact {}: {}",
                            job.getSourceArtifactId(), ex.getMessage());
                }
            }
            ArtifactRegistration registration = new ArtifactRegistration(
                    job.getName() + suffix, artifactType, "compression", job.getId(),
                    baseModelId, job.getSourceArtifactId(), payload.outputUri(), format,
                    payload.sizeBytes(), payload.checksum(), job.getConfigJson(),
                    "compress job " + job.getId());
            return artifactRegistrar.register(registration);
        } catch (Exception ex) {
            log.warn("artifact registration failed for compress job {}: {}", job.getId(), ex.getMessage());
            return null;
        }
    }
}
