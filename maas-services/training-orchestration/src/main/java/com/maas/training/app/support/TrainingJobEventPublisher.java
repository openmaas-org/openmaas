/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.training.app.support;

import com.maas.common.core.tenant.TenantContext;
import com.maas.common.redis.event.DomainEventPublisher;
import com.maas.training.app.service.TrainingRuntimeStore;
import com.maas.training.domain.entity.TrainingJob;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Map;

/** 训练任务领域事件发布（SSE）：任务快照、运行时增量进度/指标点、实时日志。 */
@Component
public class TrainingJobEventPublisher {

    private final DomainEventPublisher publisher;

    public TrainingJobEventPublisher(DomainEventPublisher publisher) {
        this.publisher = publisher;
    }

    /** 发布任务快照。 */
    public void publish(TrainingJob job) {
        if (job == null) {
            return;
        }
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("id", String.valueOf(job.getId()));
        data.put("status", job.getStatus() == null ? null : job.getStatus().wire());
        data.put("progress", job.getProgress());
        data.put("retryCount", job.getRetryCount());
        data.put("errorMessage", job.getErrorMessage());
        data.put("baseModelId", job.getBaseModelId() == null ? null : String.valueOf(job.getBaseModelId()));
        publisher.publish("training-job", tenantOf(job), data);
    }

    /**
     * 发布运行时增量：阶段、进度、步骤、指标快照与单个指标点。
     *
     * @param taskId   任务 ID
     * @param tenantId 任务所属租户
     * @param phase    阶段
     * @param progress 总进度 0-100
     * @param step     当前步
     * @param total    总步数
     * @param metrics  指标快照
     * @param point    本次持久化的指标点，可空
     */
    public void publishRuntime(String taskId, Long tenantId, String phase, int progress,
                               Long step, Long total, Map<String, Object> metrics,
                               TrainingRuntimeStore.MetricPoint point) {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("id", taskId);
        data.put("taskId", taskId);
        data.put("phase", phase);
        data.put("progress", progress);
        data.put("step", step);
        data.put("totalSteps", total);
        data.put("metrics", metrics);
        if (point != null) {
            Map<String, Object> p = new LinkedHashMap<>();
            p.put("step", point.step());
            p.put("epoch", point.epoch());
            p.put("loss", point.loss());
            p.put("learningRate", point.learningRate());
            p.put("gradNorm", point.gradNorm());
            data.put("point", p);
        }
        publisher.publish("training-runtime", tenantOf(tenantId), data);
    }

    /**
     * 发布单行实时日志。
     *
     * @param taskId   任务 ID
     * @param tenantId 任务所属租户
     * @param level    日志级别
     * @param message  日志内容
     * @param time     采集时间（ISO-8601）
     */
    public void publishLog(String taskId, Long tenantId, String level, String message, String time) {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("id", taskId);
        data.put("taskId", taskId);
        data.put("time", time);
        data.put("level", level);
        data.put("message", message);
        publisher.publish("training-log", tenantOf(tenantId), data);
    }

    /** 任务租户；缺失时回退当前上下文。 */
    private static long tenantOf(TrainingJob job) {
        return job.getTenantId() == null ? TenantContext.getTenantId() : job.getTenantId();
    }

    /** 显式租户；缺失时回退当前上下文。 */
    private static long tenantOf(Long tenantId) {
        return tenantId == null ? TenantContext.getTenantId() : tenantId;
    }
}
