/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.training.app.service;

import com.maas.training.domain.entity.TrainingJob;
import com.maas.training.domain.repository.TrainingJobRepository;
import com.maas.training.domain.vo.JobStatus;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.OffsetDateTime;
import java.util.List;

/**
 * stale queued/paused 任务清理（P0 运维收口）。
 *
 * <p>分层：app/service。超过 TTL 的 queued/paused 任务自动取消，避免永久占用队列/GPU 槽位。
 * 不删除检查点或产物。</p>
 */
@Component
public class TrainingStaleJobScheduler {

    private static final Logger log = LoggerFactory.getLogger(TrainingStaleJobScheduler.class);

    private final TrainingJobRepository jobRepository;
    private final TrainingJobCommandService commandService;
    private final boolean enabled;
    private final long queuedTtlHours;
    private final long pausedTtlHours;

    public TrainingStaleJobScheduler(TrainingJobRepository jobRepository,
                                     TrainingJobCommandService commandService,
                                     @Value("${maas.training.stale.enabled:true}") boolean enabled,
                                     @Value("${maas.training.stale.queued-ttl-hours:24}") long queuedTtlHours,
                                     @Value("${maas.training.stale.paused-ttl-hours:24}") long pausedTtlHours) {
        this.jobRepository = jobRepository;
        this.commandService = commandService;
        this.enabled = enabled;
        this.queuedTtlHours = Math.max(1, queuedTtlHours);
        this.pausedTtlHours = Math.max(1, pausedTtlHours);
    }

    /** 每小时清理一次（首启延迟 5 分钟）。 */
    @Scheduled(initialDelayString = "${maas.training.stale.initial-delay-ms:300000}",
            fixedDelayString = "${maas.training.stale.scan-interval-ms:3600000}")
    public void scan() {
        if (!enabled) {
            return;
        }
        cancelStale(JobStatus.QUEUED, queuedTtlHours, "stale queued");
        cancelStale(JobStatus.PAUSED, pausedTtlHours, "stale paused");
    }

    /** 取消超过 TTL 的任务。 */
    private void cancelStale(JobStatus status, long ttlHours, String reason) {
        OffsetDateTime cutoff = OffsetDateTime.now().minusHours(ttlHours);
        List<TrainingJob> jobs = jobRepository.findByStatus(status);
        if (jobs == null) {
            return;
        }
        for (TrainingJob job : jobs) {
            OffsetDateTime base = job.getUpdatedAt() != null ? job.getUpdatedAt() : job.getCreatedAt();
            if (base == null || base.isAfter(cutoff)) {
                continue;
            }
            try {
                commandService.cancel(job.getId());
                log.info("[STALE GC] cancelled job={} status={} ageHours={} reason={}",
                        job.getId(), status.wire(), java.time.Duration.between(base, OffsetDateTime.now()).toHours(), reason);
            } catch (Exception ex) {  // noqa: BLE001 - 单任务失败不影响批量
                log.warn("[STALE GC] cancel failed job={} status={}: {}", job.getId(), status.wire(), ex.getMessage());
            }
        }
    }
}
