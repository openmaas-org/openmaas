/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.speech.infrastructure.rpc;

import com.maas.common.core.error.ErrorCode;
import com.maas.common.core.exception.BizException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

import java.math.BigDecimal;
import java.time.Duration;

/** TTS worker 内部 HTTP 客户端。 */
@Component
public class SpeechTtsWorkerClient {

    private static final Logger log = LoggerFactory.getLogger(SpeechTtsWorkerClient.class);

    private final RestClient client;

    public SpeechTtsWorkerClient(
            @Value("${maas.speech.tts.worker-url:http://localhost:8003}") String workerUrl) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(3));
        factory.setReadTimeout(Duration.ofSeconds(10));
        this.client = RestClient.builder().baseUrl(workerUrl).requestFactory(factory).build();
    }

    /** 提交 TTS 任务。 */
    public WorkerJob submit(String jobId, String text, String voiceId, BigDecimal speed,
                            String outputUrl, String requestId, String traceId) {
        try {
            WorkerJob job = client.post().uri("/v1/tts/jobs")
                    .body(new SubmitRequest(jobId, text, voiceId, speed, outputUrl,
                            requestId, traceId))
                    .retrieve().body(WorkerJob.class);
            if (job == null) {
                throw new BizException(ErrorCode.MODEL_SERVICE_UPSTREAM_ERROR, "TTS worker returned empty");
            }
            return job;
        } catch (BizException ex) {
            throw ex;
        } catch (RestClientResponseException ex) {
            log.warn("[SPEECH TTS] submit failed jobId={} status={}", jobId, ex.getStatusCode());
            throw new BizException(ErrorCode.MODEL_SERVICE_UPSTREAM_ERROR, "TTS worker submit failed");
        } catch (Exception ex) {
            log.warn("[SPEECH TTS] submit unavailable jobId={} err={}", jobId, ex.getMessage());
            throw new BizException(ErrorCode.MODEL_SERVICE_UNAVAILABLE, "TTS worker unavailable");
        }
    }

    /** 查询任务。 */
    public WorkerJob get(String workerJobId) {
        try {
            WorkerJob job = client.get().uri("/v1/tts/jobs/{id}", workerJobId)
                    .retrieve().body(WorkerJob.class);
            if (job == null) {
                throw new BizException(ErrorCode.MODEL_SERVICE_UPSTREAM_ERROR, "TTS worker returned empty");
            }
            return job;
        } catch (BizException ex) {
            throw ex;
        } catch (RestClientResponseException ex) {
            if (ex.getStatusCode().value() == 404) {
                throw new SpeechWorkerJobNotFoundException("TTS worker job not found");
            }
            throw new BizException(ErrorCode.MODEL_SERVICE_UPSTREAM_ERROR, "TTS worker query failed");
        } catch (Exception ex) {
            throw new BizException(ErrorCode.MODEL_SERVICE_UNAVAILABLE, "TTS worker unavailable");
        }
    }

    /** 取消任务。 */
    public void cancel(String workerJobId) {
        try {
            client.post().uri("/v1/tts/jobs/{id}/cancel", workerJobId).retrieve().toBodilessEntity();
        } catch (RestClientResponseException ex) {
            if (ex.getStatusCode().value() != 404) {
                log.warn("[SPEECH TTS] cancel failed jobId={} status={}", workerJobId, ex.getStatusCode());
            }
        } catch (Exception ex) {
            log.warn("[SPEECH TTS] cancel unavailable jobId={} err={}", workerJobId, ex.getMessage());
        }
    }

    /** worker 提交请求。 */
    public record SubmitRequest(String jobId, String text, String voiceId, BigDecimal speed,
                                String outputUrl, String requestId, String traceId) {
    }

    /** worker 任务状态。 */
    public record WorkerJob(String jobId, String status, Double audioSeconds, Long outputBytes,
                            String outputSha256, String errorCode, String errorMessage) {
    }
}
