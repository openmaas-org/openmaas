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
 * 处理 TASK_ACK：受理则任务转 running，拒绝则置 failed。
 *
 * <p>分层：app。幂等：终态任务忽略。</p>
 */
@Component
public class TaskAckHandler {

    private static final Logger log = LoggerFactory.getLogger(TaskAckHandler.class);

    private final CompressionJobRepository jobRepository;
    private final CompressionPlanService planService;

    public TaskAckHandler(CompressionJobRepository jobRepository,
                          CompressionPlanService planService) {
        this.jobRepository = jobRepository;
        this.planService = planService;
    }

    /**
     * 处理受理确认。
     *
     * @param taskId  任务 ID
     * @param payload TASK_ACK
     */
    public void handle(String taskId, WsPayloads.TaskAck payload) {
        CompressionJob job = WsTaskSupport.load(jobRepository, taskId);
        if (job == null || job.isTerminal()) {
            log.warn("ignore TASK_ACK for job {}", taskId);
            return;
        }
        if (payload.accepted()) {
            job.markRunning();
            log.debug("[HUB TASK ACK] taskId={} accepted=true state=pending->running", taskId);
        } else {
            job.markFailed("compressor rejected: " + payload.reason());
            log.debug("[HUB TASK ACK] taskId={} accepted=false reason={}", taskId, payload.reason());
        }
        jobRepository.update(job);
        planService.syncFromJob(job);
    }
}
