/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.training.app.service;

import com.maas.common.core.tenant.TenantContext;
import com.maas.training.domain.entity.TrainingJob;
import com.maas.training.domain.port.TrainingCommandPort;
import com.maas.training.domain.repository.TrainingJobRepository;
import com.maas.training.domain.vo.JobStatus;
import com.maas.training.infrastructure.rpc.NodeJobClient;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.OffsetDateTime;

/**
 * 失败任务自动重试调度器（ADR-0009 P2）。
 *
 * <p>分层：app/service。周期扫描 FAILED 任务：指数退避（有上限）后 FAILED→QUEUED 重派；
 * 重试耗尽转 ABANDONED。作业级 {@code autoRetry=false} 时跳过（仅手动重试）。</p>
 */
@Component
public class TrainingRetryScheduler {

    private static final Logger log = LoggerFactory.getLogger(TrainingRetryScheduler.class);

    private final TrainingJobRepository jobRepository;
    private final TrainingJobDispatchService dispatchService;
    private final NodeJobClient nodeJobClient;
    private final TrainingCommandPort commandPort;
    private final long baseSeconds;
    private final long maxSeconds;

    public TrainingRetryScheduler(TrainingJobRepository jobRepository,
                                  TrainingJobDispatchService dispatchService,
                                  NodeJobClient nodeJobClient,
                                  TrainingCommandPort commandPort,
                                  @Value("${maas.training.retry.base-seconds:30}") long baseSeconds,
                                  @Value("${maas.training.retry.max-seconds:600}") long maxSeconds) {
        this.jobRepository = jobRepository;
        this.dispatchService = dispatchService;
        this.nodeJobClient = nodeJobClient;
        this.commandPort = commandPort;
        this.baseSeconds = Math.max(5, baseSeconds);
        this.maxSeconds = Math.max(this.baseSeconds, maxSeconds);
    }

    /** 周期扫描失败任务并决定重试/放弃。 */
    @Scheduled(fixedDelayString = "${maas.training.retry.poll-ms:15000}")
    public void scan() {
        for (TrainingJob job : jobRepository.findByStatus(JobStatus.FAILED)) {
            try {
                handle(job);
            } catch (Exception ex) {  // noqa: BLE001 - 单任务失败不影响其余
                log.warn("[JOB RETRY] handle failed job={}: {}", job.getId(), ex.getMessage());
            }
        }
    }

    /** 单个失败任务的重试判定。 */
    private void handle(TrainingJob job) {
        if (!Boolean.TRUE.equals(job.getAutoRetry())) {
            return;
        }
        if (!job.canRetry()) {
            job.markAbandoned("retry limit exhausted");
            jobRepository.update(job);
            log.warn("[JOB RETRY] job={} retry exhausted -> ABANDONED", job.getId());
            return;
        }
        OffsetDateTime base = job.getFinishedAt() != null ? job.getFinishedAt() : job.getUpdatedAt();
        if (base != null && Duration.between(base, OffsetDateTime.now()).getSeconds() < backoffSeconds(job.getRetryCount())) {
            return;
        }
        if (!nodeJobClient.containerized() && !commandPort.isTrainerOnline(TenantContext.getTenantId())) {
            log.debug("[JOB RETRY] job={} skipped, trainer offline", job.getId());
            return;
        }
        if (job.getCheckpointPath() == null || job.getCheckpointPath().isBlank()) {
            job.setCheckpointPath("latest");   // 有检查点则续跑
        }
        job.beginRetry();
        jobRepository.update(job);
        dispatchService.dispatchIfTrainerOnline(job);
        log.info("[JOB RETRY] job={} attempt={} requeued", job.getId(), job.getRetryCount());
    }

    /** 指数退避（有上限）：base * 2^attempt，封顶 maxSeconds。 */
    long backoffSeconds(Integer retryCount) {
        int attempt = retryCount == null ? 0 : retryCount;
        long value = baseSeconds * (1L << Math.min(attempt, 10));
        return Math.min(value, maxSeconds);
    }
}
