/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.training.app.service;

import com.maas.training.app.support.HeartbeatPolicy;
import com.maas.training.domain.entity.TrainingJob;
import com.maas.training.domain.repository.TrainingJobRepository;
import com.maas.training.domain.vo.JobStatus;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.OffsetDateTime;

/**
 * 作业静默超时扫描（ADR-0009 P4）：RUNNING 超时未刷新心跳 → FAILED（触发重试）。
 *
 * <p>分层：app/service。RUNNING 且无截止的任务先补种默认截止，避免永久无心跳。</p>
 */
@Component
public class TrainingHeartbeatScheduler {

    private static final Logger log = LoggerFactory.getLogger(TrainingHeartbeatScheduler.class);

    private final TrainingJobRepository jobRepository;
    private final HeartbeatPolicy policy;

    public TrainingHeartbeatScheduler(TrainingJobRepository jobRepository, HeartbeatPolicy policy) {
        this.jobRepository = jobRepository;
        this.policy = policy;
    }

    /** 周期扫描运行中任务的静默超时。 */
    @Scheduled(fixedDelayString = "${maas.training.heartbeat.scan-ms:30000}")
    public void scan() {
        OffsetDateTime now = OffsetDateTime.now();
        for (TrainingJob job : jobRepository.findByStatus(JobStatus.RUNNING)) {
            try {
                OffsetDateTime deadline = job.getHeartbeatDeadline();
                if (deadline == null) {
                    long seconds = policy.timeoutSeconds(job.getHeartbeatSeconds(), null);
                    job.setHeartbeatDeadline(now.plusSeconds(seconds));   // 首次补种
                    jobRepository.update(job);
                    continue;
                }
                if (deadline.isBefore(now)) {
                    job.markFailed("heartbeat_timeout: 作业静默超时（deadline=" + deadline + "）");
                    jobRepository.update(job);
                    log.warn("[JOB HEARTBEAT] job={} timeout -> FAILED (deadline={})", job.getId(), deadline);
                }
            } catch (Exception ex) {  // noqa: BLE001 - 单任务失败不影响其余
                log.warn("[JOB HEARTBEAT] scan failed job={}: {}", job.getId(), ex.getMessage());
            }
        }
    }
}
