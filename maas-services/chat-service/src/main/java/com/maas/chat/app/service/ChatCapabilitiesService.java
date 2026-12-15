/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.chat.app.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.maas.chat.adapter.web.dto.ChatCapabilitiesView;
import com.maas.chat.adapter.web.dto.ChatCapabilitiesView.CapabilityView;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.OffsetDateTime;

/**
 * 对话能力探测：配置开关 + 下游服务/worker/队列。
 *
 * <p>缓存 10s，避免每个前端请求都打下游；M0a 只做入口可用性，不做容量承诺。</p>
 */
@Service
public class ChatCapabilitiesService {

    private static final Logger log = LoggerFactory.getLogger(ChatCapabilitiesService.class);
    private static final long CACHE_MS = 10_000L;

    private final boolean enabled;
    private final boolean demoEnabled;
    private final String llmProvider;
    private final boolean speechEnabled;
    private final boolean imagegenEnabled;
    private final String speechUri;
    private final String asrWorkerUri;
    private final String ttsWorkerUri;
    private final String servingUri;
    private final ObjectMapper objectMapper;
    private final HttpClient httpClient;

    private volatile ChatCapabilitiesView cached;
    private volatile long cachedAt;

    public ChatCapabilitiesService(
            @Value("${maas.chat.enabled:false}") boolean enabled,
            @Value("${maas.chat.demo-enabled:false}") boolean demoEnabled,
            @Value("${maas.chat.llm-provider:platform}") String llmProvider,
            @Value("${maas.chat.speech-enabled:false}") boolean speechEnabled,
            @Value("${maas.chat.imagegen-enabled:false}") boolean imagegenEnabled,
            @Value("${maas.chat.speech-uri:http://localhost:8093}") String speechUri,
            @Value("${maas.chat.speech-asr-worker-url:http://localhost:8002}") String asrWorkerUri,
            @Value("${maas.chat.speech-tts-worker-url:http://localhost:8003}") String ttsWorkerUri,
            @Value("${maas.chat.serving-uri:http://localhost:8085}") String servingUri,
            ObjectMapper objectMapper) {
        this.enabled = enabled;
        this.demoEnabled = demoEnabled;
        this.llmProvider = llmProvider;
        this.speechEnabled = speechEnabled;
        this.imagegenEnabled = imagegenEnabled;
        this.speechUri = trim(speechUri);
        this.asrWorkerUri = trim(asrWorkerUri);
        this.ttsWorkerUri = trim(ttsWorkerUri);
        this.servingUri = trim(servingUri);
        this.objectMapper = objectMapper;
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(1))
                .build();
    }

    /**
     * 返回能力快照（10s 缓存）。
     *
     * @return 能力快照
     */
    public ChatCapabilitiesView snapshot() {
        long now = System.currentTimeMillis();
        ChatCapabilitiesView current = cached;
        if (current != null && now - cachedAt < CACHE_MS) {
            return current;
        }
        ChatCapabilitiesView fresh = probe();
        cached = fresh;
        cachedAt = now;
        return fresh;
    }

    private ChatCapabilitiesView probe() {
        CapabilityView[] speech = probeSpeech();
        CapabilityView image = probeImage();
        return new ChatCapabilitiesView("chat", "m0a", enabled, demoEnabled, llmProvider,
                speech[0], speech[1], image, OffsetDateTime.now());
    }

    private CapabilityView[] probeSpeech() {
        if (!speechEnabled) {
            CapabilityView disabled = unavailable("DISABLED");
            return new CapabilityView[]{disabled, disabled};
        }
        if (!isUp(speechUri + "/actuator/health")) {
            CapabilityView down = unavailable("SPEECH_SERVICE_DOWN");
            return new CapabilityView[]{down, down};
        }
        CapabilityView asr = isUp(asrWorkerUri + "/readyz")
                ? available() : unavailable("ASR_WORKER_NOT_READY");
        CapabilityView tts = isUp(ttsWorkerUri + "/readyz")
                ? available() : unavailable("TTS_WORKER_NOT_READY");
        return new CapabilityView[]{asr, tts};
    }

    private CapabilityView probeImage() {
        if (!imagegenEnabled) {
            return unavailable("DISABLED");
        }
        if (!isUp(servingUri + "/actuator/health")) {
            return unavailable("SERVING_SERVICE_DOWN");
        }
        try {
            HttpRequest request = HttpRequest.newBuilder(
                            URI.create(servingUri + "/api/v1/imagegen/queue/status"))
                    .timeout(Duration.ofSeconds(2))
                    .GET()
                    .build();
            HttpResponse<String> response = httpClient.send(request,
                    HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() >= 400) {
                return unavailable("QUEUE_STATUS_HTTP_" + response.statusCode());
            }
            JsonNode data = objectMapper.readTree(response.body()).path("data");
            int workers = data.path("workerCount").asInt(0);
            int idle = data.path("idleWorkers").asInt(0);
            long queued = data.path("queued").asLong(0);
            int maxQueue = data.path("maxQueueLen").asInt(0);
            if (workers <= 0) {
                return new CapabilityView("unavailable", "NO_WORKER", workers, queued);
            }
            if (maxQueue > 0 && queued >= maxQueue) {
                return new CapabilityView("unavailable", "QUEUE_FULL", workers, queued);
            }
            if (idle <= 0) {
                return new CapabilityView("degraded", "WORKERS_BUSY", workers, queued);
            }
            return new CapabilityView("available", "OK", workers, queued);
        } catch (Exception ex) {
            log.debug("[CHAT CAP] image probe failed: {}", ex.getMessage());
            return unavailable("QUEUE_STATUS_ERROR");
        }
    }

    private boolean isUp(String url) {
        try {
            HttpRequest request = HttpRequest.newBuilder(URI.create(url))
                    .timeout(Duration.ofSeconds(2))
                    .GET()
                    .build();
            return httpClient.send(request, HttpResponse.BodyHandlers.discarding()).statusCode() < 400;
        } catch (Exception ex) {
            return false;
        }
    }

    private CapabilityView available() {
        return new CapabilityView("available", "OK", null, null);
    }

    private CapabilityView unavailable(String reason) {
        return new CapabilityView("unavailable", reason, null, null);
    }

    private static String trim(String value) {
        if (value == null) {
            return "";
        }
        return value.endsWith("/") ? value.substring(0, value.length() - 1) : value;
    }
}
