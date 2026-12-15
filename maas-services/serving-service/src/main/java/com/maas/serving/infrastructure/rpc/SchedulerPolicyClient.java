/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.serving.infrastructure.rpc;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

/**
 * scheduler-service GPU 策略客户端（M2：空闲卸载/唤醒策略下发）。
 *
 * <p>分层：infrastructure。读取 runtime 生效策略并注入 serveSpec；失败降级为禁用（idle=0）。</p>
 */
@Component
public class SchedulerPolicyClient {

    private static final Logger log = LoggerFactory.getLogger(SchedulerPolicyClient.class);

    private final RestClient client;
    private final ObjectMapper objectMapper;

    public SchedulerPolicyClient(
            @Value("${maas.gpu.scheduler-uri:http://scheduler-service:8088}") String schedulerUri,
            ObjectMapper objectMapper) {
        this.client = RestClient.builder().baseUrl(schedulerUri).build();
        this.objectMapper = objectMapper;
    }

    /**
     * runtime 生效策略。
     *
     * @param runtimeType 运行时类型（wire，如 model-ollama-worker）
     * @return 策略（失败返回 idle=0/wake=false）
     */
    public Policy runtimePolicy(String runtimeType) {
        try {
            String body = client.get()
                    .uri("/api/v1/gpu-policies/runtime?scopeKey=" + runtimeType)
                    .retrieve().body(String.class);
            JsonNode data = objectMapper.readTree(body).path("data");
            boolean wake = data.path("wakeOnRequest").asBoolean(false);
            double idle = data.path("idleTtlSeconds").asDouble(0.0);
            int maxWakeups = data.path("maxConcurrentWakeups").asInt(2);
            return new Policy(idle, wake, maxWakeups);
        } catch (Exception ex) {  // noqa: BLE001 - 策略不可用时降级
            log.warn("[GPU POLICY] fetch runtime={} failed: {}", runtimeType, ex.getMessage());
            return new Policy(0.0, false, 2);
        }
    }

    /**
     * endpoint 生效策略（endpoint → runtime(model-ollama-worker) → global → 默认）。
     *
     * @param endpointId 端点 ID
     * @return 策略（失败返回 idle=0/wake=false/max=2）
     */
    public Policy endpointPolicy(String endpointId) {
        try {
            String body = client.get()
                    .uri("/api/v1/gpu-policies/endpoint?scopeKey=" + endpointId
                            + "&runtimeKey=model-ollama-worker")
                    .retrieve().body(String.class);
            JsonNode data = objectMapper.readTree(body).path("data");
            boolean wake = data.path("wakeOnRequest").asBoolean(false);
            double idle = data.path("idleTtlSeconds").asDouble(0.0);
            int maxWakeups = data.path("maxConcurrentWakeups").asInt(2);
            return new Policy(idle, wake, maxWakeups);
        } catch (Exception ex) {  // noqa: BLE001 - 策略不可用时降级
            log.warn("[GPU POLICY] fetch endpoint={} failed: {}", endpointId, ex.getMessage());
            return new Policy(0.0, false, 2);
        }
    }

    /**
     * 生效策略。
     *
     * @param idleTtlSeconds      空闲卸载阈值（秒）
     * @param wakeOnRequest       是否请求到达自动唤醒
     * @param maxConcurrentWakeups 最大并发冷启动数
     */
    public record Policy(double idleTtlSeconds, boolean wakeOnRequest, int maxConcurrentWakeups) {
    }
}
