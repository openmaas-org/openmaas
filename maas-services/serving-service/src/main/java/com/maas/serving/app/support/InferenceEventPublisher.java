/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.serving.app.support;

import com.maas.common.redis.event.DomainEventPublisher;
import com.maas.serving.domain.entity.InferenceInstance;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Map;

/** 推理实例领域事件发布（SSE）。topic=inference-instance。 */
@Component
public class InferenceEventPublisher {

    private final DomainEventPublisher publisher;

    public InferenceEventPublisher(DomainEventPublisher publisher) {
        this.publisher = publisher;
    }

    /** 发布实例快照。 */
    public void publish(InferenceInstance instance) {
        if (instance == null) {
            return;
        }
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("id", String.valueOf(instance.getId()));
        data.put("status", instance.getStatus() == null ? null : instance.getStatus().wire());
        data.put("baseModelId", instance.getBaseModelId() == null ? null : String.valueOf(instance.getBaseModelId()));
        data.put("errorMessage", instance.getErrorMessage());
        publisher.publish("inference-instance", data);
    }

    /**
     * 发布实时日志（Redis → SSE topic=inference-log）。
     *
     * @param logId       日志行 ID（用于前端去重）
     * @param endpointId  端点 ID
     * @param taskId      运行时任务 ID
     * @param tenantId    租户 ID
     * @param level       级别
     * @param message     内容
     * @param time        采集时间
     */
    public void publishLog(Long logId, Long endpointId, String taskId, long tenantId,
                           String level, String message, String time) {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("id", logId == null ? null : String.valueOf(logId));
        data.put("endpointId", endpointId == null ? null : String.valueOf(endpointId));
        data.put("taskId", taskId);
        data.put("time", time);
        data.put("level", level);
        data.put("message", message);
        publisher.publish("inference-log", tenantId, data);
    }
}
