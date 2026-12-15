/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.speech.app.service;

import com.maas.speech.domain.entity.SpeechJob;
import com.maas.speech.domain.repository.SpeechJobRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;

/** 租约过期回收：标记失败、清理对象、退款并释放 lease。 */
@Service
public class SpeechJobReaper {

    private static final Logger log = LoggerFactory.getLogger(SpeechJobReaper.class);

    private final SpeechJobRepository repository;
    private final SpeechJobService jobService;
    private final Duration resultTtl;
    private final Duration chatResultTtl;

    public SpeechJobReaper(SpeechJobRepository repository, SpeechJobService jobService,
                           @Value("${maas.speech.result-ttl-hours:720}") long resultTtlHours,
                           @Value("${maas.speech.chat-result-ttl-hours:24}") long chatTtlHours) {
        this.repository = repository;
        this.jobService = jobService;
        this.resultTtl = Duration.ofHours(Math.max(1, resultTtlHours));
        this.chatResultTtl = Duration.ofHours(Math.max(1, chatTtlHours));
    }

    /** 每 5s 回收租约过期任务。 */
    @Scheduled(fixedDelayString = "${maas.speech.reaper.interval-ms:5000}")
    public void reap() {
        for (SpeechJob job : repository.findExpiredRunning(20)) {
            jobService.cancelWorker(job);
            repository.markFailed(job.getId(), "LEASE_EXPIRED", "任务执行超时",
                    Instant.now().plus("chat".equals(job.getSource())
                            ? chatResultTtl : resultTtl));
            jobService.deleteInput(job);
            jobService.deleteOutput(job);
            jobService.releaseOnTerminal(job);
            log.warn("[SPEECH] reaped expired lease jobId={} worker={}", job.getId(), job.getWorkerId());
        }
    }
}
