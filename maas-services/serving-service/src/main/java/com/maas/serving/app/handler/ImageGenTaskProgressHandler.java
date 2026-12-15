/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.serving.app.handler;

import com.maas.common.runtime.ws.WsPayloads;
import com.maas.serving.app.service.ImageGenTaskService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * 图像生成 TASK_PROGRESS：按 phase 推进状态；NODE_STATUS 心跳续租。
 *
 * <p>分层：app/handler。</p>
 */
@Component
public class ImageGenTaskProgressHandler {

    private static final Logger log = LoggerFactory.getLogger(ImageGenTaskProgressHandler.class);

    private final ImageGenTaskService taskService;

    public ImageGenTaskProgressHandler(ImageGenTaskService taskService) {
        this.taskService = taskService;
    }

    /** 处理进度（阶段迁移幂等）。 */
    public void handle(String taskId, String workerId, WsPayloads.TaskProgress payload) {
        Long id = parseId(taskId);
        if (id == null) {
            return;
        }
        try {
            taskService.applyProgress(id, workerId, payload.phase(), payload.progress(),
                    toInt(payload.step()), toInt(payload.totalSteps()), toInt(payload.etaSeconds()),
                    payload.leaseToken());
            log.debug("[IMAGEGEN PROGRESS] taskId={} phase={} progress={} step={}/{}",
                    taskId, payload.phase(), payload.progress(), payload.step(),
                    payload.totalSteps());
        } catch (Exception ex) {  // noqa: BLE001 - 租约失效/乱序进度忽略
            log.debug("[IMAGEGEN PROGRESS] ignored taskId={} phase={}: {}",
                    taskId, payload.phase(), ex.getMessage());
        }
    }

    /** NODE_STATUS 心跳续租。 */
    public void heartbeat(String taskId, String workerId) {
        Long id = parseId(taskId);
        if (id == null) {
            return;
        }
        try {
            taskService.heartbeat(id, workerId);
        } catch (Exception ex) {  // noqa: BLE001 - 租约已过期由 reaper 处理
            log.debug("[IMAGEGEN HEARTBEAT] ignored taskId={}: {}", taskId, ex.getMessage());
        }
    }

    private static Integer toInt(Long value) {
        return value == null ? null : value.intValue();
    }

    private static Long parseId(String taskId) {
        try {
            return taskId == null ? null : Long.valueOf(taskId);
        } catch (NumberFormatException ex) {
            return null;
        }
    }
}
