/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.dataset.app.handler;

import com.fasterxml.jackson.databind.JsonNode;
import com.maas.common.runtime.ws.WsPayloads;
import com.maas.dataset.domain.entity.DatasetImportTask;
import com.maas.dataset.domain.repository.DatasetImportTaskRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/** 处理 TASK_PROGRESS：回写进度。 */
@Component
public class TaskProgressHandler {

    private static final Logger log = LoggerFactory.getLogger(TaskProgressHandler.class);

    private final DatasetImportTaskRepository repository;
    private final com.maas.dataset.app.support.DatasetImportEventPublisher eventPublisher;

    public TaskProgressHandler(DatasetImportTaskRepository repository,
                               com.maas.dataset.app.support.DatasetImportEventPublisher eventPublisher) {
        this.repository = repository;
        this.eventPublisher = eventPublisher;
    }

    /** 处理进度上报。 */
    public void handle(String taskId, WsPayloads.TaskProgress payload) {
        DatasetImportTask task = WsTaskSupport.load(repository, taskId);
        if (task == null || task.isTerminal()
                || task.getStatus() == com.maas.dataset.domain.vo.ImportStatus.PAUSED) {
            return;
        }
        JsonNode metrics = payload.metrics();
        // 字节驱动：优先 downloadedBytes；兼容旧运行时的 uploadedBytes。
        Long downloaded = longValue(metrics, "downloadedBytes");
        if (downloaded == null) {
            downloaded = longValue(metrics, "uploadedBytes");
        }
        task.updateProgress(payload.progress(), downloaded, longValue(metrics, "totalBytes"),
                intValue(payload.step(), metrics, "completedFiles"),
                intValue(payload.totalSteps(), metrics, "totalFiles"),
                longValue(metrics, "reusedBytes"));
        repository.update(task);
        eventPublisher.publish(task, longValue(metrics, "speedBps"), longValue(metrics, "sampledAt"));
        log.debug("[HUB TASK PROGRESS] taskId={} phase={} progress={}", taskId, payload.phase(), payload.progress());
    }

    private Long longValue(JsonNode metrics, String field) {
        return metrics != null && metrics.hasNonNull(field) ? metrics.path(field).asLong() : null;
    }

    private Integer intValue(Long primary, JsonNode metrics, String fallback) {
        if (primary != null) {
            return primary.intValue();
        }
        return metrics != null && metrics.hasNonNull(fallback) ? metrics.path(fallback).asInt() : null;
    }
}
