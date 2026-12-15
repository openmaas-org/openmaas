/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.serving.app.service;

import com.maas.serving.domain.entity.InferenceInstance;
import com.maas.serving.domain.repository.InferenceInstanceRepository;
import com.maas.serving.domain.vo.InstanceStatus;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 推理端点健康探测（liveness/readiness）。
 *
 * <p>分层：app/service。周期探测 RUNNING 实例；连续失败达到阈值置 FAILED，
 * 避免“进程活着但模型不可用”长期显示 RUNNING。</p>
 */
@Component
public class InferenceHealthScheduler {

    private static final Logger log = LoggerFactory.getLogger(InferenceHealthScheduler.class);

    private final InferenceInstanceRepository instanceRepository;
    private final com.maas.serving.app.support.InferenceEventPublisher eventPublisher;
    private final boolean enabled;
    private final int failureThreshold;
    private final Duration timeout;
    private final HttpClient client;
    private final Map<Long, Integer> failures = new ConcurrentHashMap<>();
    private final Set<Long> warmed = ConcurrentHashMap.newKeySet();
    private final boolean warmupEnabled;
    private final Duration warmupTimeout;

    public InferenceHealthScheduler(InferenceInstanceRepository instanceRepository,
                                    com.maas.serving.app.support.InferenceEventPublisher eventPublisher,
                                    @Value("${maas.serving.health.enabled:true}") boolean enabled,
                                    @Value("${maas.serving.health.failure-threshold:3}") int failureThreshold,
                                    @Value("${maas.serving.health.timeout-seconds:3}") long timeoutSeconds,
                                    @Value("${maas.serving.warmup.enabled:true}") boolean warmupEnabled,
                                    @Value("${maas.serving.warmup.timeout-seconds:120}") long warmupTimeoutSeconds) {
        this.instanceRepository = instanceRepository;
        this.eventPublisher = eventPublisher;
        this.enabled = enabled;
        this.failureThreshold = Math.max(1, failureThreshold);
        this.timeout = Duration.ofSeconds(Math.max(1, timeoutSeconds));
        this.warmupEnabled = warmupEnabled;
        this.warmupTimeout = Duration.ofSeconds(Math.max(5, warmupTimeoutSeconds));
        this.client = HttpClient.newBuilder().connectTimeout(this.timeout).build();
    }

    /** 周期扫描（默认 30s）。 */
    @Scheduled(initialDelayString = "${maas.serving.health.initial-delay-ms:10000}",
            fixedDelayString = "${maas.serving.health.scan-interval-ms:30000}")
    public void scan() {
        if (!enabled) {
            return;
        }
        List<InferenceInstance> running = instanceRepository.findByStatus(InstanceStatus.RUNNING);
        if (running == null) {
            return;
        }
        for (InferenceInstance instance : running) {
            boolean ok = probe(instance);
            if (ok) {
                failures.remove(instance.getId());
                instance.updateHealth(true);
                instanceRepository.update(instance);
                if (warmupEnabled && warmed.add(instance.getId())) {
                    long firstTokenMs = warmup(instance);
                    if (firstTokenMs > 0) {
                        log.info("[INFER WARMUP] instance={} firstTokenMs={}", instance.getId(), firstTokenMs);
                    } else {
                        log.warn("[INFER WARMUP] instance={} failed, will retry next scan", instance.getId());
                        warmed.remove(instance.getId());
                    }
                }
                continue;
            }
            int count = failures.merge(instance.getId(), 1, Integer::sum);
            instance.updateHealth(false);
            if (count >= failureThreshold) {
                instance.markFailed("health check failed " + count + " times");
                failures.remove(instance.getId());
                instanceRepository.update(instance);
                eventPublisher.publish(instance);
                log.warn("[INFER HEALTH] instance={} marked FAILED after {} failures", instance.getId(), count);
            } else {
                instanceRepository.update(instance);
                log.warn("[INFER HEALTH] instance={} unhealthy ({}/{})", instance.getId(), count, failureThreshold);
            }
        }
    }

    /** 探测实例：liveness + readiness；兼容 vLLM 的 /health。 */
    private boolean probe(InferenceInstance instance) {
        String url = instance.getEndpointUrl();
        if (url == null || url.isBlank()) {
            return false;
        }
        String base = baseUrl(url);
        boolean live = get(base + "/healthz/live");
        if (!live) {
            live = get(base + "/health");   // vLLM 兼容
        }
        boolean ready = get(base + "/healthz/ready");
        if (!ready) {
            ready = get(base + "/v1/models"); // inference-worker / vLLM 就绪兜底
        }
        return live && ready;
    }

    private boolean get(String url) {
        try {
            HttpRequest request = HttpRequest.newBuilder(URI.create(url))
                    .timeout(timeout).GET().build();
            int code = client.send(request, HttpResponse.BodyHandlers.discarding()).statusCode();
            return code >= 200 && code < 300;
        } catch (Exception ex) {  // noqa: BLE001 - 探测失败即 unhealthy
            return false;
        }
    }

    /**
     * 就绪后主动发一次最小流式 chat，提前触发模型图/缓存并记录首 token。
     *
     * @return 首 token 毫秒；失败返回 0
     */
    private long warmup(InferenceInstance instance) {
        String url = instance.getEndpointUrl();
        if (url == null || url.isBlank()) {
            return 0;
        }
        String target = url.endsWith("/v1") ? url + "/chat/completions" : baseUrl(url) + "/v1/chat/completions";
        String body = "{\"model\":\"default\",\"messages\":[{\"role\":\"user\",\"content\":\"hi\"}],"
                + "\"max_tokens\":1,\"stream\":true}";
        long started = System.currentTimeMillis();
        try {
            HttpRequest request = HttpRequest.newBuilder(URI.create(target))
                    .timeout(warmupTimeout)
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(body)).build();
            HttpResponse<java.util.stream.Stream<String>> response =
                    client.send(request, HttpResponse.BodyHandlers.ofLines());
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                return 0;
            }
            try (java.util.stream.Stream<String> lines = response.body()) {
                Iterator<String> iterator = lines.iterator();
                while (iterator.hasNext()) {
                    String line = iterator.next();
                    if (line != null && line.contains("\"content\"")) {
                        return System.currentTimeMillis() - started;
                    }
                }
            }
        } catch (Exception ex) {  // noqa: BLE001 - 预热失败不改变健康状态
            log.debug("[INFER WARMUP] instance={} error={}", instance.getId(), ex.getMessage());
        }
        return 0;
    }

    /** 去掉 endpointUrl 的 /v1 后缀。 */
    private static String baseUrl(String url) {
        String base = url.endsWith("/") ? url.substring(0, url.length() - 1) : url;
        if (base.endsWith("/v1")) {
            base = base.substring(0, base.length() - 3);
        }
        return base;
    }
}
