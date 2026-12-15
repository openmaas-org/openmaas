/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.speech.app.service;

import com.maas.common.core.exception.BizException;
import com.maas.speech.domain.entity.SpeechJob;
import com.maas.speech.domain.repository.SpeechJobRepository;
import com.maas.speech.domain.vo.SpeechMode;
import com.maas.speech.infrastructure.rpc.SpeechAsrWorkerClient;
import com.maas.speech.infrastructure.rpc.SpeechAuditClient;
import com.maas.speech.infrastructure.rpc.SpeechWorkerJobNotFoundException;
import com.maas.speech.infrastructure.rpc.SpeechTtsWorkerClient;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;

/** ASR 任务轮询：把 worker 终态写回 speech_job。 */
@Service
public class SpeechJobPoller {

    private static final Logger log = LoggerFactory.getLogger(SpeechJobPoller.class);

    private final SpeechJobRepository repository;
    private final SpeechAsrWorkerClient asrWorker;
    private final SpeechTtsWorkerClient ttsWorker;
    private final SpeechJobService jobService;
    private final SpeechAuditClient audit;
    private final Duration resultTtl;
    private final Duration chatResultTtl;

    public SpeechJobPoller(SpeechJobRepository repository, SpeechAsrWorkerClient asrWorker,
                           SpeechTtsWorkerClient ttsWorker, SpeechJobService jobService,
                           SpeechAuditClient audit,
                           @Value("${maas.speech.result-ttl-hours:720}") long resultTtlHours,
                           @Value("${maas.speech.chat-result-ttl-hours:24}") long chatTtlHours) {
        this.repository = repository;
        this.asrWorker = asrWorker;
        this.ttsWorker = ttsWorker;
        this.jobService = jobService;
        this.audit = audit;
        this.resultTtl = Duration.ofHours(Math.max(1, resultTtlHours));
        this.chatResultTtl = Duration.ofHours(Math.max(1, chatTtlHours));
    }

    /** 每 1s 轮询运行中任务。 */
    @Scheduled(fixedDelayString = "${maas.speech.poll.interval-ms:1000}")
    public void poll() {
        for (SpeechJob job : repository.findRunning(20)) {
            if (job.getWorkerJobId() == null) {
                continue;
            }
            try {
                if (job.getMode() == SpeechMode.TTS) {
                    handleTts(job, ttsWorker.get(job.getWorkerJobId()));
                } else {
                    handleAsr(job, asrWorker.get(job.getWorkerJobId()));
                }
            } catch (SpeechWorkerJobNotFoundException ex) {
                failLostWorkerJob(job, ex.getMessage());
            } catch (BizException ex) {
                log.debug("[SPEECH] poll skipped jobId={} err={}", job.getId(), ex.getMessage());
            }
        }
    }

    private void failLostWorkerJob(SpeechJob job, String message) {
        if (jobService.retryLost(job)) {
            log.warn("[SPEECH] worker job lost; retry scheduled jobId={} attempts={}",
                    job.getId(), job.getAttempts() + 1);
            return;
        }
        jobService.deleteInput(job);
        jobService.deleteOutput(job);
        repository.markFailed(job.getId(), "WORKER_JOB_NOT_FOUND",
                message == null ? "语音任务已失效" : message, expiresAt(job));
        jobService.releaseOnTerminal(job);
        log.warn("[SPEECH] worker job lost jobId={} source={}", job.getId(), job.getSource());
    }

    /** 处理 ASR worker 状态。 */
    private void handleAsr(SpeechJob job, SpeechAsrWorkerClient.WorkerJob result) {
        String status = result.status() == null ? "" : result.status();
        Instant expiresAt = expiresAt(job);
        switch (status) {
            case "succeeded" -> {
                jobService.deleteInput(job);
                if (result.transcript() == null || result.transcript().isBlank()) {
                    repository.markFailed(job.getId(), "ASR_NO_SPEECH",
                            "未识别到有效语音，请更换语言或重新录制", expiresAt);
                    jobService.releaseOnTerminal(job);
                    audit.record(job, "speech.asr.failed", Map.of("code", "ASR_NO_SPEECH"));
                    log.info("[SPEECH] empty transcript jobId={}", job.getId());
                    return;
                }
                Long audioMs = result.audioSeconds() == null ? null
                        : Math.round(result.audioSeconds() * 1000);
                repository.markSucceeded(job.getId(), result.transcript(),
                        result.detectedLanguage(), result.detectedLanguageProbability(),
                        audioMs, expiresAt);
                int seconds = audioMs == null ? 0 : Math.round(audioMs / 1000.0f);
                jobService.settleOnTerminal(job, seconds);
                audit.record(job, "speech.asr.succeeded", Map.of("audioSeconds", seconds));
                log.info("[SPEECH] asr succeeded jobId={} serviceId={} engine={} language={} "
                                + "detected={} probability={} audioMs={} latencyMs={} chars={}",
                        job.getId(), job.getServiceId(), job.getEngineId(), job.getLanguage(),
                        result.detectedLanguage(), result.detectedLanguageProbability(), audioMs,
                        Duration.between(job.getCreatedAt(), Instant.now()).toMillis(),
                        result.transcript() == null ? 0 : result.transcript().length());
            }
            case "failed" -> {
                jobService.deleteInput(job);
                repository.markFailed(job.getId(),
                        result.errorCode() == null ? "ASR_FAILED" : result.errorCode(),
                        safeMessage(result.errorMessage()), expiresAt);
                jobService.releaseOnTerminal(job);
                audit.record(job, "speech.asr.failed",
                        Map.of("code", result.errorCode() == null ? "ASR_FAILED" : result.errorCode()));
                log.info("[SPEECH] asr failed jobId={} serviceId={} engine={} language={} "
                                + "detected={} code={} latencyMs={}",
                        job.getId(), job.getServiceId(), job.getEngineId(), job.getLanguage(),
                        result.detectedLanguage(), result.errorCode(),
                        Duration.between(job.getCreatedAt(), Instant.now()).toMillis());
            }
            case "cancelled" -> {
                jobService.deleteInput(job);
                repository.markCancelled(job.getId(), expiresAt);
                jobService.releaseOnTerminal(job);
                audit.record(job, "speech.asr.cancelled", Map.of("mode", "asr"));
            }
            default -> {
                // queued/running：继续保持租约，等待下一轮
            }
        }
    }

    /** 处理 TTS worker 状态。 */
    private void handleTts(SpeechJob job, SpeechTtsWorkerClient.WorkerJob result) {
        String status = result.status() == null ? "" : result.status();
        Instant expiresAt = expiresAt(job);
        switch (status) {
            case "succeeded" -> {
                Long audioMs = result.audioSeconds() == null ? null
                        : Math.round(result.audioSeconds() * 1000);
                repository.markTtsSucceeded(job.getId(),
                        result.outputBytes() == null ? 0 : result.outputBytes(), audioMs,
                        result.outputSha256(), expiresAt);
                int seconds = audioMs == null ? 0 : Math.round(audioMs / 1000.0f);
                jobService.settleOnTerminal(job, seconds);
                audit.record(job, "speech.tts.succeeded", Map.of("audioSeconds", seconds,
                        "bytes", result.outputBytes() == null ? 0 : result.outputBytes()));
                log.info("[SPEECH] tts succeeded jobId={} bytes={} audioMs={}",
                        job.getId(), result.outputBytes(), audioMs);
            }
            case "failed" -> {
                jobService.deleteOutput(job);
                repository.markFailed(job.getId(),
                        result.errorCode() == null ? "TTS_FAILED" : result.errorCode(),
                        safeMessage(result.errorMessage()), expiresAt);
                jobService.releaseOnTerminal(job);
                audit.record(job, "speech.tts.failed",
                        Map.of("code", result.errorCode() == null ? "TTS_FAILED" : result.errorCode()));
                log.info("[SPEECH] tts failed jobId={} code={}", job.getId(), result.errorCode());
            }
            case "cancelled" -> {
                jobService.deleteOutput(job);
                repository.markCancelled(job.getId(), expiresAt);
                jobService.releaseOnTerminal(job);
                audit.record(job, "speech.tts.cancelled", Map.of("mode", "tts"));
            }
            default -> {
                // queued/running：继续保持租约，等待下一轮
            }
        }
    }

    private Instant expiresAt(SpeechJob job) {
        return Instant.now().plus("chat".equals(job.getSource()) ? chatResultTtl : resultTtl);
    }

    /** 错误摘要限制长度，避免写入超长文本。 */
    private static String safeMessage(String message) {
        if (message == null || message.isBlank()) {
            return "语音识别失败";
        }
        return message.length() > 500 ? message.substring(0, 500) : message;
    }
}
