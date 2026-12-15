/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.image.app.support;

import com.maas.common.redis.event.DomainEventPublisher;
import com.maas.image.domain.entity.BuildTask;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 镜像构建领域事件发布（经 Redis Pub/Sub → SSE 推送）。topic=image-build。
 *
 * <p>分层：app/support。</p>
 */
@Component
public class BuildTaskEventPublisher {

    private final DomainEventPublisher publisher;

    public BuildTaskEventPublisher(DomainEventPublisher publisher) {
        this.publisher = publisher;
    }

    /** 发布构建任务快照。 */
    public void publish(BuildTask task) {
        if (task == null) {
            return;
        }
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("id", String.valueOf(task.getId()));
        data.put("specId", task.getSpecId() == null ? null : String.valueOf(task.getSpecId()));
        data.put("status", task.getStatus() == null ? null : task.getStatus().wire());
        data.put("progress", task.getProgress());
        data.put("phase", task.getPhase());
        data.put("retryCount", task.getRetryCount());
        data.put("errorMessage", task.getErrorMessage());
        data.put("imageRepository", task.getImageRepository());
        data.put("imageDigest", task.getImageDigest());
        publisher.publish("image-build", data);
    }
}
