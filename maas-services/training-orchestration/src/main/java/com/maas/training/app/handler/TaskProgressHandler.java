/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.training.app.handler;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.maas.common.runtime.ws.WsPayloads;
import com.maas.training.app.service.TrainingCheckpointService;
import com.maas.training.app.service.TrainingHeartbeatService;
import com.maas.training.app.service.TrainingRuntimeStore;
import com.maas.training.app.support.TrainingJobEventPublisher;
import com.maas.training.domain.entity.TrainingJob;
import com.maas.training.domain.repository.TrainingJobRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.Map;

/**
 * 处理 TASK_PROGRESS：回写训练进度并记录实时指标点。
 *
 * <p>分层：app。</p>
 */
@Component
public class TaskProgressHandler {

    private static final Logger log = LoggerFactory.getLogger(TaskProgressHandler.class);

    private final TrainingJobRepository jobRepository;
    private final TrainingRuntimeStore runtimeStore;
    private final ObjectMapper objectMapper;
    private final TrainingHeartbeatService heartbeatService;
    private final TrainingCheckpointService checkpointService;
    private final TrainingJobEventPublisher eventPublisher;

    public TaskProgressHandler(TrainingJobRepository jobRepository,
                               TrainingRuntimeStore runtimeStore,
                               ObjectMapper objectMapper,
                               TrainingHeartbeatService heartbeatService,
                               TrainingCheckpointService checkpointService,
                               TrainingJobEventPublisher eventPublisher) {
        this.jobRepository = jobRepository;
        this.runtimeStore = runtimeStore;
        this.objectMapper = objectMapper;
        this.heartbeatService = heartbeatService;
        this.checkpointService = checkpointService;
        this.eventPublisher = eventPublisher;
    }

    /**
     * 处理进度上报。
     *
     * @param taskId  任务 ID
     * @param payload 进度负载
     */
    public void handle(String taskId, WsPayloads.TaskProgress payload) {
        // 检查点元数据落库（即使任务已终态也保留，供回填/续训使用）
        if ("checkpoint".equalsIgnoreCase(payload.phase()) && payload.metrics() != null) {
            try {
                checkpointService.upsertFromEvent(taskId, payload.metrics());
            } catch (Exception ex) {  // noqa: BLE001 - 落库失败不影响进度处理
                log.warn("[CKPT EVENT] persist failed job={}: {}", taskId, ex.getMessage());
            }
        }
        TrainingJob job = WsTaskSupport.load(jobRepository, taskId);
        if (job == null || job.isTerminal()) {
            return;
        }
        job.updateProgress(payload.progress());
        heartbeatService.refresh(job, payload.phase());
        if (payload.metrics() != null && !payload.metrics().isNull()) {
            job.setMetricsJson(payload.metrics().toString());   // F7：指标落库
        }
        jobRepository.update(job);
        java.util.Map<String, Object> metrics = toMap(payload.metrics());
        TrainingRuntimeStore.MetricPoint point = runtimeStore.onProgress(
                taskId, payload.phase(), payload.progress(), payload.step(),
                payload.totalSteps(), metrics);
        eventPublisher.publishRuntime(taskId, job.getTenantId(), payload.phase(), payload.progress(),
                payload.step(), payload.totalSteps(), metrics, point);
        log.debug("train progress job={} phase={} progress={} step={}/{}",
                taskId, payload.phase(), payload.progress(), payload.step(), payload.totalSteps());
    }

    /** JsonNode 指标 → Map（null 安全）。 */
    private Map<String, Object> toMap(com.fasterxml.jackson.databind.JsonNode node) {
        if (node == null || node.isNull()) {
            return null;
        }
        return objectMapper.convertValue(node, new com.fasterxml.jackson.core.type.TypeReference<>() {
        });
    }
}
