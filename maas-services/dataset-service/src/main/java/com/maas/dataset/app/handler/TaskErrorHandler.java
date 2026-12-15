/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.dataset.app.handler;

import com.maas.common.runtime.ws.WsPayloads;
import com.maas.dataset.domain.entity.DatasetImportTask;
import com.maas.dataset.domain.repository.DatasetImportTaskRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/** 处理 TASK_ERROR：任务置 failed。 */
@Component
public class TaskErrorHandler {

    private static final Logger log = LoggerFactory.getLogger(TaskErrorHandler.class);

    private final DatasetImportTaskRepository repository;

    public TaskErrorHandler(DatasetImportTaskRepository repository) {
        this.repository = repository;
    }

    /** 处理失败上报。 */
    public void handle(String taskId, WsPayloads.TaskError payload) {
        DatasetImportTask task = WsTaskSupport.load(repository, taskId);
        if (task == null || task.isTerminal()
                || task.getStatus() == com.maas.dataset.domain.vo.ImportStatus.PAUSED) {
            log.warn("ignore TASK_ERROR for import task {}", taskId);
            return;
        }
        task.markFailed(payload.code() + ": " + payload.message());
        repository.update(task);
        log.warn("[HUB TASK ERROR] taskId={} errorCode={} errorMessage={} state->failed",
                taskId, payload.code(), payload.message());
    }
}
