/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.serving.app.handler;

import com.maas.common.runtime.ws.WsPayloads;
import com.maas.serving.app.service.ImageGenTaskService;
import com.maas.serving.domain.port.ImageGenWorkerCatalog;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * 图像生成 TASK_ACK：受理后 leased→loading；拒绝则 failed 并释放槽位。
 *
 * <p>分层：app/handler。</p>
 */
@Component
public class ImageGenTaskAckHandler {

    private static final Logger log = LoggerFactory.getLogger(ImageGenTaskAckHandler.class);

    private final ImageGenTaskService taskService;
    private final ImageGenWorkerCatalog workerCatalog;

    public ImageGenTaskAckHandler(ImageGenTaskService taskService,
                                  ImageGenWorkerCatalog workerCatalog) {
        this.taskService = taskService;
        this.workerCatalog = workerCatalog;
    }

    /** 处理 ACK。 */
    public void handle(String taskId, String workerId, WsPayloads.TaskAck payload) {
        Long id = parseId(taskId);
        if (id == null) {
            return;
        }
        if (!payload.accepted()) {
            try {
                taskService.markFailed(id, workerId, "WORKER_REJECTED",
                        "worker rejected: " + payload.reason(), payload.leaseToken());
                workerCatalog.release(workerId);
            } catch (Exception ex) {  // noqa: BLE001 - 租约已变化时不释放新槽位
                log.warn("[IMAGEGEN ACK] reject handling failed taskId={}: {}",
                        taskId, ex.getMessage());
            }
            log.warn("[IMAGEGEN ACK] taskId={} nodeId={} rejected={}",
                    taskId, workerId, payload.reason());
            return;
        }
        try {
            taskService.markLoading(id, workerId, payload.leaseToken());
        } catch (Exception ex) {  // noqa: BLE001 - 状态已变化，由结果/回收器兜底
            log.warn("[IMAGEGEN ACK] markLoading failed taskId={} nodeId={}: {}",
                    taskId, workerId, ex.getMessage());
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
