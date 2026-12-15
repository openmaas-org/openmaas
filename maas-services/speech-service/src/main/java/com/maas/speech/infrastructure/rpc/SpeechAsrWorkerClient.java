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

import java.time.Duration;

/** ASR worker 内部 HTTP 客户端。 */
@Component
public class SpeechAsrWorkerClient {

    private static final Logger log = LoggerFactory.getLogger(SpeechAsrWorkerClient.class);

    private final RestClient client;

    public SpeechAsrWorkerClient(
            @Value("${maas.speech.asr.worker-url:http://localhost:8002}") String workerUrl) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(3));
        factory.setReadTimeout(Duration.ofSeconds(60));
        this.client = RestClient.builder().baseUrl(workerUrl).requestFactory(factory).build();
    }

    /** 提交 ASR 任务。 */
    public WorkerJob submit(String jobId, String inputUrl, String language,
                            String requestId, String traceId) {
        try {
            WorkerJob job = client.post().uri("/v1/asr/jobs")
                    .body(new SubmitRequest(jobId, inputUrl, language, requestId, traceId))
                    .retrieve().body(WorkerJob.class);
            if (job == null) {
                throw new BizException(ErrorCode.MODEL_SERVICE_UPSTREAM_ERROR, "ASR worker returned empty");
            }
            return job;
        } catch (BizException ex) {
            throw ex;
        } catch (RestClientResponseException ex) {
            log.warn("[SPEECH ASR] submit failed jobId={} status={}", jobId, ex.getStatusCode());
            throw new BizException(ErrorCode.MODEL_SERVICE_UPSTREAM_ERROR, "ASR worker submit failed");
        } catch (Exception ex) {
            log.warn("[SPEECH ASR] submit unavailable jobId={} err={}", jobId, ex.getMessage());
            throw new BizException(ErrorCode.MODEL_SERVICE_UNAVAILABLE, "ASR worker unavailable");
        }
    }

    /** 探测音频语言；不创建转写任务。 */
    public DetectResult detect(String inputUrl) {
        try {
            DetectResult result = client.post().uri("/v1/asr/detect")
                    .body(new DetectRequest(inputUrl))
                    .retrieve().body(DetectResult.class);
            if (result == null) {
                throw new BizException(ErrorCode.MODEL_SERVICE_UPSTREAM_ERROR,
                        "ASR worker returned empty");
            }
            return result;
        } catch (BizException ex) {
            throw ex;
        } catch (RestClientResponseException ex) {
            log.warn("[SPEECH ASR] detect failed status={}", ex.getStatusCode());
            throw new BizException(ErrorCode.MODEL_SERVICE_UPSTREAM_ERROR,
                    "ASR language detect failed");
        } catch (Exception ex) {
            log.warn("[SPEECH ASR] detect unavailable err={}", ex.getMessage());
            throw new BizException(ErrorCode.MODEL_SERVICE_UNAVAILABLE,
                    "ASR worker unavailable");
        }
    }

    /** 查询任务。 */
    public WorkerJob get(String workerJobId) {
        try {
            WorkerJob job = client.get().uri("/v1/asr/jobs/{id}", workerJobId)
                    .retrieve().body(WorkerJob.class);
            if (job == null) {
                throw new BizException(ErrorCode.MODEL_SERVICE_UPSTREAM_ERROR, "ASR worker returned empty");
            }
            return job;
        } catch (BizException ex) {
            throw ex;
        } catch (RestClientResponseException ex) {
            if (ex.getStatusCode().value() == 404) {
                throw new SpeechWorkerJobNotFoundException("ASR worker job not found");
            }
            throw new BizException(ErrorCode.MODEL_SERVICE_UPSTREAM_ERROR, "ASR worker query failed");
        } catch (Exception ex) {
            throw new BizException(ErrorCode.MODEL_SERVICE_UNAVAILABLE, "ASR worker unavailable");
        }
    }

    /** 取消任务；worker 已不存在视为成功。 */
    public void cancel(String workerJobId) {
        try {
            client.post().uri("/v1/asr/jobs/{id}/cancel", workerJobId).retrieve().toBodilessEntity();
        } catch (RestClientResponseException ex) {
            if (ex.getStatusCode().value() != 404) {
                log.warn("[SPEECH ASR] cancel failed jobId={} status={}", workerJobId, ex.getStatusCode());
            }
        } catch (Exception ex) {
            log.warn("[SPEECH ASR] cancel unavailable jobId={} err={}", workerJobId, ex.getMessage());
        }
    }

    /** worker 提交请求。 */
    public record SubmitRequest(String jobId, String inputUrl, String language,
                                String requestId, String traceId) {
    }

    /** 语言探测请求。 */
    public record DetectRequest(String inputUrl) {
    }

    /** 语言探测结果。 */
    public record DetectResult(String language, Double probability, Double audioSeconds) {
    }

    /** worker 任务状态。 */
    public record WorkerJob(String jobId, String status, String transcript,
                            String detectedLanguage, Double detectedLanguageProbability,
                            Double audioSeconds, String errorCode, String errorMessage) {
    }
}
