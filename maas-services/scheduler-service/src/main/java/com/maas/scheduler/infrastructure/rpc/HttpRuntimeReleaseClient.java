/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.scheduler.infrastructure.rpc;

import com.maas.common.core.tenant.TenantContext;
import com.maas.scheduler.app.port.RuntimeReleaseClient;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.util.Set;

/**
 * HTTP 释放客户端（M2）：调用 serving/training 内部接口。
 *
 * <p>分层：infrastructure。超时 10s，最多重试 3 次（指数退避）。</p>
 */
@Component
public class HttpRuntimeReleaseClient implements RuntimeReleaseClient {

    private static final Logger log = LoggerFactory.getLogger(HttpRuntimeReleaseClient.class);
    private static final Set<String> INFERENCE_TYPES = Set.of(
            "model-ollama-worker", "inference-worker", "model-inference-worker");

    private final RestClient servingClient;
    private final RestClient trainingClient;

    public HttpRuntimeReleaseClient(
            @Value("${maas.services.serving-uri:http://serving-service:8085}") String servingUri,
            @Value("${maas.services.training-uri:http://training-service:8083}") String trainingUri) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(10_000);
        factory.setReadTimeout(10_000);
        this.servingClient = RestClient.builder().baseUrl(servingUri).requestFactory(factory).build();
        this.trainingClient = RestClient.builder().baseUrl(trainingUri).requestFactory(factory).build();
    }

    @Override
    public boolean release(String runtimeType, String taskId) {
        String path;
        RestClient client;
        if (INFERENCE_TYPES.contains(runtimeType)) {
            client = servingClient;
            path = "/internal/inference-endpoints/" + taskId + "/release";
        } else if ("model-trainer".equals(runtimeType)) {
            client = trainingClient;
            path = "/internal/training-jobs/" + taskId + "/pause";
        } else {
            log.warn("[GPU RELEASE] unsupported runtimeType={}", runtimeType);
            return false;
        }
        for (int attempt = 1; attempt <= 3; attempt++) {
            try {
                client.post().uri(path)
                        .header(TenantContext.TENANT_HEADER, String.valueOf(TenantContext.getTenantId()))
                        .retrieve().toBodilessEntity();
                return true;
            } catch (Exception ex) {  // noqa: BLE001 - 重试后判定
                log.warn("[GPU RELEASE] attempt={} runtimeType={} taskId={} failed: {}",
                        attempt, runtimeType, taskId, ex.getMessage());
                if (attempt < 3) {
                    try {
                        Thread.sleep(200L * attempt);
                    } catch (InterruptedException ie) {
                        Thread.currentThread().interrupt();
                        return false;
                    }
                }
            }
        }
        return false;
    }
}
