/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.speech.app.service;

import com.maas.common.core.exception.BizException;
import com.maas.common.minio.MinioTemplate;
import com.maas.speech.domain.entity.SpeechJob;
import com.maas.speech.domain.repository.SpeechJobRepository;
import com.maas.speech.infrastructure.rpc.SpeechAsrWorkerClient;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.Instant;

/** ASR 任务调度：领取 queued 任务并提交 worker。 */
@Service
public class SpeechJobDispatcher {

    private static final Logger log = LoggerFactory.getLogger(SpeechJobDispatcher.class);

    private final SpeechJobRepository repository;
    private final SpeechAsrWorkerClient worker;
    private final MinioTemplate minio;
    private final SpeechJobService jobService;
    private final int leaseSeconds;
    private final String workerId;

    public SpeechJobDispatcher(SpeechJobRepository repository, SpeechAsrWorkerClient worker,
                               MinioTemplate minio, SpeechJobService jobService,
                               @Value("${maas.speech.lease.asr-seconds:300}") int leaseSeconds,
                               @Value("${HOSTNAME:speech-service}") String workerId) {
        this.repository = repository;
        this.worker = worker;
        this.minio = minio;
        this.jobService = jobService;
        this.leaseSeconds = Math.max(60, leaseSeconds);
        this.workerId = workerId;
    }

    /** 每 1s 领取并提交排队任务。 */
    @Scheduled(fixedDelayString = "${maas.speech.dispatch.interval-ms:1000}")
    public void dispatch() {
        for (SpeechJob job : repository.findQueued(5)) {
            if (!repository.lease(job.getId(), workerId, Instant.now().plusSeconds(leaseSeconds))) {
                continue;
            }
            dispatchOne(job);
        }
    }

    /** 提交单个任务；失败时删除输入并标记失败。 */
    private void dispatchOne(SpeechJob job) {
        if (job.getInputBucket() == null || job.getInputObjectKey() == null) {
            repository.markFailed(job.getId(), "INPUT_MISSING", "输入音频不存在",
                    Instant.now().plusSeconds(86400));
            return;
        }
        try {
            String inputUrl = minio.presignGetInternal(job.getInputBucket(), job.getInputObjectKey(), 900);
            var result = worker.submit(String.valueOf(job.getId()), inputUrl, job.getLanguage(),
                    job.getRequestId(), job.getTraceId());
            repository.attachWorkerJob(job.getId(), result.jobId(),
                    Instant.now().plusSeconds(leaseSeconds));
            log.info("[SPEECH] dispatched jobId={} workerJobId={}", job.getId(), result.jobId());
        } catch (BizException ex) {
            jobService.deleteInput(job);
            repository.markFailed(job.getId(), "ASR_UNAVAILABLE", "语音识别服务暂不可用",
                    Instant.now().plusSeconds(86400));
            jobService.releaseOnTerminal(job);
            log.warn("[SPEECH] dispatch failed jobId={} err={}", job.getId(), ex.getMessage());
        } catch (Exception ex) {
            jobService.deleteInput(job);
            repository.markFailed(job.getId(), "ASR_UNAVAILABLE", "语音识别服务暂不可用",
                    Instant.now().plusSeconds(86400));
            jobService.releaseOnTerminal(job);
            log.warn("[SPEECH] dispatch failed jobId={} err={}", job.getId(), ex.getMessage());
        }
    }
}
