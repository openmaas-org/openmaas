/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.dataset.app.support;

import com.maas.common.redis.event.DomainEventPublisher;
import com.maas.dataset.domain.entity.DatasetScanTask;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Map;

/** 数据集扫描领域事件发布（Redis → SSE）。topic=dataset-asset-scan。 */
@Component
public class DatasetScanEventPublisher {

    private final DomainEventPublisher publisher;

    public DatasetScanEventPublisher(DomainEventPublisher publisher) {
        this.publisher = publisher;
    }

    /** 发布扫描任务快照（可带 group/phase）。 */
    public void publish(DatasetScanTask task, String groupKey, String phase) {
        if (task == null) {
            return;
        }
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("id", String.valueOf(task.getId()));
        data.put("datasetId", task.getDatasetId() == null ? null : String.valueOf(task.getDatasetId()));
        data.put("status", task.getStatus() == null ? null : task.getStatus().wire());
        data.put("progress", task.getProgress());
        data.put("retryCount", task.getRetryCount());
        data.put("errorMessage", task.getErrorMessage() == null ? "" : task.getErrorMessage());
        if (groupKey != null) {
            data.put("group", groupKey);
        }
        if (phase != null) {
            data.put("phase", phase);
        }
        publisher.publish("dataset-asset-scan", data);
    }
}
