/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.dataset.app.support;

import com.maas.common.redis.event.DomainEventPublisher;
import com.maas.dataset.domain.entity.DatasetTransformTask;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Map;

/** 数据集派生处理事件发布（Redis → SSE）。topic=dataset-transform。 */
@Component
public class DatasetTransformEventPublisher {

    private final DomainEventPublisher publisher;

    public DatasetTransformEventPublisher(DomainEventPublisher publisher) {
        this.publisher = publisher;
    }

    /** 发布派生任务快照。 */
    public void publish(DatasetTransformTask task) {
        if (task == null) {
            return;
        }
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("id", String.valueOf(task.getId()));
        data.put("datasetId", task.getDatasetId() == null ? null : String.valueOf(task.getDatasetId()));
        data.put("status", task.getStatus() == null ? null : task.getStatus().wire());
        data.put("progress", task.getProgress());
        data.put("derivedDatasetId", task.getDerivedDatasetId() == null ? null
                : String.valueOf(task.getDerivedDatasetId()));
        data.put("errorMessage", task.getErrorMessage() == null ? "" : task.getErrorMessage());
        publisher.publish("dataset-transform", data);
    }
}
