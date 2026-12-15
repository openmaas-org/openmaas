/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.serving.app.handler;

import com.maas.common.runtime.ws.WsPayloads;
import com.maas.serving.app.service.InferenceLogService;
import com.maas.serving.domain.entity.InferenceInstance;
import com.maas.serving.domain.repository.InferenceInstanceRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * 处理 TASK_RESULT：成功则实例 running（取 metrics.endpointUrl）；取消则 stopped。
 *
 * <p>分层：app。</p>
 */
@Component
public class TaskResultHandler {

    private static final Logger log = LoggerFactory.getLogger(TaskResultHandler.class);

    private final InferenceInstanceRepository instanceRepository;
    private final InferenceLogService logService;
    private final com.maas.serving.app.support.InferenceEventPublisher eventPublisher;

    public TaskResultHandler(InferenceInstanceRepository instanceRepository,
                             InferenceLogService logService,
                             com.maas.serving.app.support.InferenceEventPublisher eventPublisher) {
        this.instanceRepository = instanceRepository;
        this.logService = logService;
        this.eventPublisher = eventPublisher;
    }

    /**
     * 处理终态结果。
     *
     * @param taskId  任务 ID
     * @param nodeId  上报节点
     * @param payload 结果负载
     */
    public void handle(String taskId, String nodeId, WsPayloads.TaskResult payload) {
        InferenceInstance instance = WsTaskSupport.load(instanceRepository, taskId);
        if (instance == null || instance.isDeletable()
                || !WsTaskSupport.ownedByNode(instance, nodeId)) {
            log.warn("ignore TASK_RESULT for instance {} from stale node {}", taskId, nodeId);
            return;
        }
        if ("cancelled".equals(payload.status())) {
            instance.markStopped();
            instanceRepository.update(instance);
            eventPublisher.publish(instance);
            logService.append(taskId, "WARN", "cancelled");
            log.debug("[HUB TASK RESULT] taskId={} status=cancelled state->stopped", taskId);
            return;
        }
        if (!"succeeded".equals(payload.status())) {
            instance.markFailed("inference worker returned status=" + payload.status());
            instanceRepository.update(instance);
            eventPublisher.publish(instance);
            logService.append(taskId, "ERROR", "unexpected result status=" + payload.status());
            log.debug("[HUB TASK RESULT] taskId={} status={} state->failed", taskId, payload.status());
            return;
        }
        String endpointUrl = payload.metrics() == null
                ? null : payload.metrics().path("endpointUrl").asText(null);
        if (endpointUrl == null || endpointUrl.isBlank()) {
            endpointUrl = payload.outputUri();
        }
        instance.markRunning(endpointUrl);
        instanceRepository.update(instance);
        eventPublisher.publish(instance);
        logService.append(taskId, "INFO", "running at " + endpointUrl);
        log.info("[HUB TASK RESULT] taskId={} status=succeeded endpointUrl={} state->running",
                taskId, endpointUrl);
    }
}
