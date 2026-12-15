/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.dataset.app.support;

import com.maas.common.redis.event.DomainEventPublisher;
import com.maas.dataset.domain.entity.DatasetImportTask;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 数据集导入领域事件发布（经 Redis Pub/Sub → SSE 推送）。
 *
 * <p>分层：app/support。topic=dataset-import。</p>
 */
@Component
public class DatasetImportEventPublisher {

    private final DomainEventPublisher publisher;

    public DatasetImportEventPublisher(DomainEventPublisher publisher) {
        this.publisher = publisher;
    }

    /** 发布导入任务快照，不含速率。 */
    public void publish(DatasetImportTask task) {
        publish(task, null, null);
    }

    /** 发布导入任务快照，可附带服务端滑动窗口速率。 */
    public void publish(DatasetImportTask task, Long speedBps, Long sampledAt) {
        if (task == null) {
            return;
        }
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("id", String.valueOf(task.getId()));
        data.put("datasetId", task.getDatasetId() == null ? null : String.valueOf(task.getDatasetId()));
        data.put("status", task.getStatus() == null ? null : task.getStatus().wire());
        data.put("progress", task.getProgress());
        data.put("downloadedBytes", task.getDownloadedBytes());
        data.put("totalBytes", task.getTotalBytes());
        data.put("reusedBytes", task.getReusedBytes());
        data.put("speedBps", speedBps);
        data.put("sampledAt", sampledAt);
        data.put("completedFiles", task.getCompletedFiles());
        data.put("totalFiles", task.getTotalFiles());
        data.put("retryCount", task.getRetryCount());
        data.put("errorMessage", task.getErrorMessage());
        publisher.publish("dataset-import", data);
    }
}
