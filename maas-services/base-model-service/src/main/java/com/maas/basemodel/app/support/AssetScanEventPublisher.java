/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.basemodel.app.support;

import com.maas.basemodel.domain.entity.ModelAssetScanTask;
import com.maas.common.redis.event.DomainEventPublisher;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 基模收尾扫描领域事件发布（Redis → SSE）。topic=asset-scan。
 *
 * <p>分层：app/support。</p>
 */
@Component
public class AssetScanEventPublisher {

    private final DomainEventPublisher publisher;

    public AssetScanEventPublisher(DomainEventPublisher publisher) {
        this.publisher = publisher;
    }

    /** 发布扫描任务快照。 */
    public void publish(ModelAssetScanTask task) {
        publish(task, null, null);
    }

    /** 发布扫描任务快照（可带当前 variant/phase）。 */
    public void publish(ModelAssetScanTask task, String variant, String phase) {
        if (task == null) {
            return;
        }
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("id", String.valueOf(task.getId()));
        data.put("baseModelId", task.getBaseModelId() == null ? null : String.valueOf(task.getBaseModelId()));
        data.put("status", task.getStatus() == null ? null : task.getStatus().wire());
        data.put("progress", task.getProgress());
        data.put("retryCount", task.getRetryCount());
        data.put("errorMessage", task.getErrorMessage() == null ? "" : task.getErrorMessage());
        if (variant != null) {
            data.put("variant", variant);
        }
        if (phase != null) {
            data.put("phase", phase);
        }
        publisher.publish("asset-scan", data);
    }
}
