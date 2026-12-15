/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.basemodel.app.support;

import com.maas.basemodel.domain.entity.ModelPullTask;
import com.maas.common.redis.event.DomainEventPublisher;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 拉取任务领域事件发布（经 Redis Pub/Sub → SSE 推送）。
 *
 * <p>分层：app/support。状态转换/进度更新后调用，广播任务快照。</p>
 */
@Component
public class PullTaskEventPublisher {

    private static final Logger log = LoggerFactory.getLogger(PullTaskEventPublisher.class);

    private final DomainEventPublisher publisher;

    public PullTaskEventPublisher(DomainEventPublisher publisher) {
        this.publisher = publisher;
    }

    /** 发布任务快照（topic=pull-task），不含速率。 */
    public void publish(ModelPullTask task) {
        publish(task, null, null);
    }

    /** 发布任务快照（topic=pull-task），可附带服务端滑动窗口速率。 */
    public void publish(ModelPullTask task, Long speedBps, Long sampledAt) {
        if (task == null) {
            return;
        }
        try {
            Map<String, Object> data = new LinkedHashMap<>();
            data.put("id", String.valueOf(task.getId()));
            data.put("baseModelId", task.getBaseModelId() == null ? null
                    : String.valueOf(task.getBaseModelId()));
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
            data.put("errorMessage", task.getErrorMessage() == null ? "" : task.getErrorMessage());
            publisher.publish("pull-task", data);
        } catch (Exception ex) {  // noqa: BLE001 - 推送失败不影响主流程
            log.debug("[EVENT PUBLISH] pull-task failed: {}", ex.getMessage());
        }
    }
}
