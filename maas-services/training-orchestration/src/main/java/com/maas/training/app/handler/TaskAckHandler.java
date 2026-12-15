/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.training.app.handler;

import com.maas.common.runtime.ws.WsPayloads;
import com.maas.training.domain.entity.TrainingJob;
import com.maas.training.domain.repository.TrainingJobRepository;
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

    private final TrainingJobRepository jobRepository;

    public TaskAckHandler(TrainingJobRepository jobRepository) {
        this.jobRepository = jobRepository;
    }

    /**
     * 处理受理确认。
     *
     * @param taskId  任务 ID
     * @param payload TASK_ACK
     */
    public void handle(String taskId, WsPayloads.TaskAck payload) {
        TrainingJob job = WsTaskSupport.load(jobRepository, taskId);
        if (job == null || job.isTerminal()) {
            log.warn("ignore TASK_ACK for job {}", taskId);
            return;
        }
        if (payload.accepted()) {
            job.markRunning();
        } else {
            job.markFailed("trainer rejected: " + payload.reason());
        }
        jobRepository.update(job);
    }
}
