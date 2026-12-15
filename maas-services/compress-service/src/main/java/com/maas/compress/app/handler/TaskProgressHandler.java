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
 * 处理 TASK_PROGRESS：回写压缩进度。
 *
 * <p>分层：app。</p>
 */
@Component
public class TaskProgressHandler {

    private static final Logger log = LoggerFactory.getLogger(TaskProgressHandler.class);

    private final CompressionJobRepository jobRepository;
    private final CompressionPlanService planService;

    public TaskProgressHandler(CompressionJobRepository jobRepository,
                               CompressionPlanService planService) {
        this.jobRepository = jobRepository;
        this.planService = planService;
    }

    /**
     * 处理进度上报。
     *
     * @param taskId  任务 ID
     * @param payload 进度负载
     */
    public void handle(String taskId, WsPayloads.TaskProgress payload) {
        CompressionJob job = WsTaskSupport.load(jobRepository, taskId);
        if (job == null || job.isTerminal()) {
            return;
        }
        job.updateProgress(payload.progress());
        jobRepository.update(job);
        planService.syncFromJob(job);
        log.debug("[HUB TASK PROGRESS] taskId={} phase={} progress={}", taskId, payload.phase(), payload.progress());
    }
}
