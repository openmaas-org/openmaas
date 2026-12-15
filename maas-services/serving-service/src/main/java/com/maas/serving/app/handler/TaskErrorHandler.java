/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.serving.app.handler;

import com.maas.common.runtime.ws.WsPayloads;
import com.maas.serving.app.service.InferenceLogService;
import com.maas.serving.app.support.ErrorMessageSanitizer;
import com.maas.serving.domain.entity.InferenceInstance;
import com.maas.serving.domain.repository.InferenceInstanceRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * 处理 TASK_ERROR：实例置 failed。
 *
 * <p>分层：app。</p>
 */
@Component
public class TaskErrorHandler {

    private static final Logger log = LoggerFactory.getLogger(TaskErrorHandler.class);

    private final InferenceInstanceRepository instanceRepository;
    private final InferenceLogService logService;

    public TaskErrorHandler(InferenceInstanceRepository instanceRepository,
                            InferenceLogService logService) {
        this.instanceRepository = instanceRepository;
        this.logService = logService;
    }

    /**
     * 处理失败上报。
     *
     * @param taskId  任务 ID
     * @param nodeId  上报节点
     * @param payload 错误负载
     */
    public void handle(String taskId, String nodeId, WsPayloads.TaskError payload) {
        InferenceInstance instance = WsTaskSupport.load(instanceRepository, taskId);
        if (instance == null || !WsTaskSupport.ownedByNode(instance, nodeId)) {
            return;
        }
        String message = ErrorMessageSanitizer.sanitize(payload.message(), 2000);
        instance.markFailed(payload.code() + ": " + message);
        instanceRepository.update(instance);
        String detail = payload.detail() == null || payload.detail().isBlank()
                ? "" : "\n" + ErrorMessageSanitizer.sanitize(payload.detail(), 4000);
        logService.append(taskId, "ERROR", payload.code() + ": " + message + detail);
        log.warn("[HUB TASK ERROR] taskId={} errorCode={} errorMessage={} state->failed",
                taskId, payload.code(), message);
    }
}
