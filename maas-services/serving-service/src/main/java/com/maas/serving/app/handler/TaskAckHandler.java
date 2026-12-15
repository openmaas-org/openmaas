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
 * 处理 TASK_ACK：拒绝则实例 failed。
 *
 * <p>分层：app。受理后进入 deploying，成功由 TASK_RESULT 置 running。</p>
 */
@Component
public class TaskAckHandler {

    private static final Logger log = LoggerFactory.getLogger(TaskAckHandler.class);

    private final InferenceInstanceRepository instanceRepository;
    private final InferenceLogService logService;

    public TaskAckHandler(InferenceInstanceRepository instanceRepository,
                          InferenceLogService logService) {
        this.instanceRepository = instanceRepository;
        this.logService = logService;
    }

    /**
     * 处理受理确认。
     *
     * @param taskId  任务 ID
     * @param nodeId  上报节点
     * @param payload TASK_ACK
     */
    public void handle(String taskId, String nodeId, WsPayloads.TaskAck payload) {
        InferenceInstance instance = WsTaskSupport.load(instanceRepository, taskId);
        if (instance == null || !WsTaskSupport.ownedByNode(instance, nodeId)) {
            log.warn("ignore TASK_ACK for instance {} from stale node {}", taskId, nodeId);
            return;
        }
        if (!payload.accepted()) {
            instance.markFailed("inference worker rejected: " + payload.reason());
            instanceRepository.update(instance);
            logService.append(taskId, "ERROR", "rejected: " + payload.reason());
            log.debug("[HUB TASK ACK] taskId={} accepted=false reason={}", taskId, payload.reason());
        } else {
            logService.append(taskId, "INFO", "task accepted");
            log.debug("[HUB TASK ACK] taskId={} accepted=true", taskId);
        }
    }
}
