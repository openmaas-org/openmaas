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
 * 图像生成 TASK_SNAPSHOT：持久化过程快照元数据并更新任务最新快照。
 *
 * <p>分层：app/handler。</p>
 */
@Component
public class ImageGenTaskSnapshotHandler {

    private static final Logger log = LoggerFactory.getLogger(ImageGenTaskSnapshotHandler.class);

    private final ImageGenTaskService taskService;

    public ImageGenTaskSnapshotHandler(ImageGenTaskService taskService) {
        this.taskService = taskService;
    }

    /** 处理快照上报；租约失效/重复上报忽略。 */
    public void handle(String taskId, String workerId, WsPayloads.TaskSnapshot payload) {
        Long id = parseId(taskId);
        if (id == null || payload == null || payload.step() == null
                || payload.totalSteps() == null) {
            return;
        }
        try {
            taskService.recordSnapshot(id, workerId, payload.step().intValue(),
                    payload.totalSteps().intValue(), payload.bucket(), payload.key(),
                    payload.checksum(), payload.sizeBytes());
            log.info("[IMAGEGEN SNAPSHOT] taskId={} step={}/{} key={}", taskId,
                    payload.step(), payload.totalSteps(), payload.key());
        } catch (Exception ex) {  // noqa: BLE001 - 乱序/租约失效快照忽略
            log.debug("[IMAGEGEN SNAPSHOT] ignored taskId={} step={}: {}",
                    taskId, payload.step(), ex.getMessage());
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
