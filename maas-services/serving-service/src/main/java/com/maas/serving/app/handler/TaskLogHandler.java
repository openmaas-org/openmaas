/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.serving.app.handler;

import com.maas.common.runtime.ws.WsPayloads;
import com.maas.serving.app.service.InferenceLogService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * 处理 TASK_LOG：写入实例日志缓冲。
 *
 * <p>分层：app。</p>
 */
@Component
public class TaskLogHandler {

    private static final Logger log = LoggerFactory.getLogger(TaskLogHandler.class);

    private final InferenceLogService logService;

    public TaskLogHandler(InferenceLogService logService) {
        this.logService = logService;
    }

    /**
     * 处理运行日志。
     *
     * @param taskId  任务 ID
     * @param payload 日志负载
     */
    public void handle(String taskId, WsPayloads.TaskLog payload) {
        logService.append(taskId, payload.level(), payload.message());
        log.debug("[HUB TASK LOG] taskId={} level={} message={}",
                taskId, payload.level(), payload.message());
    }
}
