/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.training.app.handler;

import com.maas.common.runtime.ws.WsPayloads;
import com.maas.training.app.service.TrainingHeartbeatService;
import com.maas.training.app.service.TrainingJobLogService;
import com.maas.training.domain.repository.TrainingJobRepository;
import com.maas.training.app.service.TrainingRuntimeStore;
import com.maas.training.app.support.TrainingJobEventPublisher;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * 处理 TASK_LOG：写入训练运行时日志缓冲。
 *
 * <p>分层：app。</p>
 */
@Component
public class TaskLogHandler {

    private static final Logger log = LoggerFactory.getLogger(TaskLogHandler.class);

    private final TrainingRuntimeStore runtimeStore;
    private final TrainingJobLogService logService;
    private final TrainingJobRepository jobRepository;
    private final TrainingHeartbeatService heartbeatService;
    private final TrainingJobEventPublisher eventPublisher;

    public TaskLogHandler(TrainingRuntimeStore runtimeStore, TrainingJobLogService logService,
                          TrainingJobRepository jobRepository, TrainingHeartbeatService heartbeatService,
                          TrainingJobEventPublisher eventPublisher) {
        this.runtimeStore = runtimeStore;
        this.logService = logService;
        this.jobRepository = jobRepository;
        this.heartbeatService = heartbeatService;
        this.eventPublisher = eventPublisher;
    }

    /**
     * 处理运行日志。
     *
     * @param taskId  任务 ID
     * @param payload 日志负载
     */
    public void handle(String taskId, WsPayloads.TaskLog payload) {
        runtimeStore.onLog(taskId, payload.level(), payload.message());
        logService.append(taskId, payload.level(), payload.message());   // P3：日志持久化
        jobRepository.findById(parseId(taskId)).ifPresent(job -> {       // P4：日志刷新心跳
            if (!job.isTerminal()) {
                heartbeatService.refresh(job, null);
                jobRepository.update(job);
            }
            eventPublisher.publishLog(taskId, job.getTenantId(), payload.level(), payload.message(),
                    java.time.OffsetDateTime.now().toString());
        });
        log.debug("[HUB TASK LOG] taskId={} level={} message={}",
                taskId, payload.level(), payload.message());
    }

    /** 解析任务 ID（非法返回 -1）。 */
    private static Long parseId(String taskId) {
        try {
            return Long.parseLong(taskId);
        } catch (NumberFormatException ex) {
            return -1L;
        }
    }
}
