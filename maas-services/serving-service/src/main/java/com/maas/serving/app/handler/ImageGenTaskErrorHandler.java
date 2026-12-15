/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.serving.app.handler;

import com.maas.common.runtime.ws.WsPayloads;
import com.maas.serving.app.service.ImageGenTaskService;
import com.maas.serving.app.service.ImageGenTaskSettlementService;
import com.maas.serving.domain.entity.ImageGenTask;
import com.maas.serving.domain.port.ImageGenWorkerCatalog;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * 图像生成 TASK_ERROR：任务 failed 并释放 worker 槽位。
 *
 * <p>分层：app/handler。</p>
 */
@Component
public class ImageGenTaskErrorHandler {

    private static final Logger log = LoggerFactory.getLogger(ImageGenTaskErrorHandler.class);

    private final ImageGenTaskService taskService;
    private final ImageGenWorkerCatalog workerCatalog;
    private final ImageGenTaskSettlementService settlementService;

    public ImageGenTaskErrorHandler(ImageGenTaskService taskService,
                                    ImageGenWorkerCatalog workerCatalog,
                                    ImageGenTaskSettlementService settlementService) {
        this.taskService = taskService;
        this.workerCatalog = workerCatalog;
        this.settlementService = settlementService;
    }

    /** 处理失败上报。 */
    public void handle(String taskId, String workerId, WsPayloads.TaskError payload) {
        Long id = parseId(taskId);
        if (id == null) {
            return;
        }
        try {
            ImageGenTask task = taskService.markFailed(id, workerId, payload.code().name(),
                    payload.message(), payload.leaseToken());
            settlementService.settle(task, "imagegen.fail");
            workerCatalog.release(workerId);
            log.warn("[IMAGEGEN ERROR] taskId={} code={} message={}",
                    taskId, payload.code(), payload.message());
        } catch (Exception ex) {  // noqa: BLE001 - 租约失效由 reaper 兜底
            log.warn("[IMAGEGEN ERROR] markFailed failed taskId={}: {}", taskId, ex.getMessage());
        }
    }

    private static Long parseId(String taskId) {
        try {
            return taskId == null ? null : Long.valueOf(taskId);
        } catch (NumberFormatException ex) {
            return null;
        }
    }
}
