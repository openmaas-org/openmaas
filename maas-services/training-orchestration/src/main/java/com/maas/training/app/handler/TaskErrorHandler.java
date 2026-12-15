/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.training.app.handler;

import com.maas.common.runtime.ws.WsPayloads;
import com.maas.training.domain.entity.TrainingJob;
import com.maas.training.domain.repository.TrainingJobRepository;
import com.maas.training.domain.vo.JobStatus;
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

    private final TrainingJobRepository jobRepository;

    public TaskErrorHandler(TrainingJobRepository jobRepository) {
        this.jobRepository = jobRepository;
    }

    /**
     * 处理失败上报。
     *
     * @param taskId  任务 ID
     * @param payload 错误负载
     */
    public void handle(String taskId, WsPayloads.TaskError payload) {
        TrainingJob job = WsTaskSupport.load(jobRepository, taskId);
        if (job == null || job.isTerminal()) {
            log.warn("ignore TASK_ERROR for job {}", taskId);
            return;
        }
        if (job.getStatus() == JobStatus.PAUSED) {
            // 暂停中：运行时停止可能被强杀（exit 137 等），不应覆盖 PAUSED（ADR-0009）
            log.info("ignore TASK_ERROR for paused job {}: {}", taskId, payload.message());
            return;
        }
        if (!payload.retryable()) {
            // 非可重试错误码：停用自动重试，避免对确定性失败反复重派（ADR-0009 重试语义）
            job.setAutoRetry(false);
        }
        job.markFailed(payload.code() + ": " + payload.message());
        jobRepository.update(job);
        log.warn("training job {} failed: {} retryable={}", taskId, payload.code(), payload.retryable());
    }
}
