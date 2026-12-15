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
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

/** 过期清理：删除输入/输出对象并把任务置 expired。 */
@Service
public class SpeechJobCleanupScheduler {

    private static final Logger log = LoggerFactory.getLogger(SpeechJobCleanupScheduler.class);

    private final SpeechJobRepository repository;
    private final SpeechJobService jobService;

    public SpeechJobCleanupScheduler(SpeechJobRepository repository, SpeechJobService jobService) {
        this.repository = repository;
        this.jobService = jobService;
    }

    /** 每 10 分钟清理过期结果。 */
    @Scheduled(initialDelayString = "${maas.speech.cleanup.initial-delay-ms:1000}",
            fixedDelayString = "${maas.speech.cleanup.interval-ms:600000}")
    public void cleanup() {
        for (SpeechJob job : repository.findExpiredTerminal(50)) {
            jobService.deleteInput(job);
            jobService.deleteOutput(job);
            repository.markExpired(job.getId());
            log.info("[SPEECH] expired jobId={} mode={}", job.getId(), job.getMode().wire());
        }
    }
}
