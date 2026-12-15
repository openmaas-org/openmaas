/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.compress.app.handler;

import com.maas.common.runtime.ws.WsPayloads;
import com.maas.compress.app.service.CompressionPlanService;
import com.maas.compress.domain.entity.CompressionJob;
import com.maas.compress.domain.repository.CompressionJobRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * 处理 TASK_ERROR：任务置 failed。
 *
 * <p>分层：app。</p>
 */
@Component
public class TaskErrorHandler {

    private static final Logger log = LoggerFactory.getLogger(TaskErrorHandler.class);

    private final CompressionJobRepository jobRepository;
    private final CompressionPlanService planService;

    public TaskErrorHandler(CompressionJobRepository jobRepository,
                            CompressionPlanService planService) {
        this.jobRepository = jobRepository;
        this.planService = planService;
    }

    /**
     * 处理失败上报。
     *
     * @param taskId  任务 ID
     * @param payload 错误负载
     */
    public void handle(String taskId, WsPayloads.TaskError payload) {
        CompressionJob job = WsTaskSupport.load(jobRepository, taskId);
        if (job == null || job.isTerminal()) {
            log.warn("ignore TASK_ERROR for job {}", taskId);
            return;
        }
        job.markFailed(payload.code() + ": " + payload.message());
        jobRepository.update(job);
        planService.syncFromJob(job);
        log.warn("[HUB TASK ERROR] taskId={} errorCode={} errorMessage={} state->failed",
                taskId, payload.code(), payload.message());
    }
}
