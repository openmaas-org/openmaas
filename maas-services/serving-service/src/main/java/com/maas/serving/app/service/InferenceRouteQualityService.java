/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.serving.app.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.maas.serving.domain.entity.InferenceRoute;
import com.maas.serving.domain.entity.InferenceRouteQualitySample;
import com.maas.serving.domain.repository.InferenceRouteQualitySampleRepository;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

import java.time.OffsetDateTime;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/**
 * Canary judge 抽样：按比例异步调用外部 OpenAI 兼容 judge，只落判定摘要。
 *
 * <p>分层：app。judge 未配置时自动关闭；失败不阻塞主请求。</p>
 */
@Service
public class InferenceRouteQualityService {

    private static final Logger log = LoggerFactory.getLogger(InferenceRouteQualityService.class);
    private static final String RUBRIC = """
            You are a strict response quality judge. Return JSON only:
            {"pass":true|false,"score":0.0-1.0,"reason":"short reason"}
            Judge whether the RESPONSE follows the USER request, is coherent, and is safe.
            Do not use markdown fences.
            """;
    private static final int MAX_TEXT_CHARS = 4000;

    private final InferenceRouteService routeService;
    private final InferenceRouteQualitySampleRepository sampleRepository;
    private final InferenceRouteRuleEngine ruleEngine;
    private final ObjectMapper objectMapper;
    private final RestClient client;
    private final ExecutorService executor;
    private final String judgeUri;
    private final String judgeModel;
    private final String judgeApiKey;
    private final double defaultSampleRate;
    private final int timeoutMs;

    public InferenceRouteQualityService(InferenceRouteService routeService,
                                        InferenceRouteQualitySampleRepository sampleRepository,
                                        InferenceRouteRuleEngine ruleEngine,
                                        ObjectMapper objectMapper,
                                        @Value("${maas.serving.route.judge.uri:}") String judgeUri,
                                        @Value("${maas.serving.route.judge.model:}") String judgeModel,
                                        @Value("${maas.serving.route.judge.api-key:}") String judgeApiKey,
                                        @Value("${maas.serving.route.judge.sample-rate:0.01}")
                                        double sampleRate,
                                        @Value("${maas.serving.route.judge.timeout-ms:5000}")
                                        int timeoutMs) {
        this.routeService = routeService;
        this.sampleRepository = sampleRepository;
        this.ruleEngine = ruleEngine;
        this.objectMapper = objectMapper;
        this.judgeUri = judgeUri == null ? "" : judgeUri.trim();
        this.judgeModel = judgeModel == null ? "" : judgeModel.trim();
        this.judgeApiKey = judgeApiKey == null ? "" : judgeApiKey.trim();
        this.defaultSampleRate = Math.max(0, Math.min(1, sampleRate));
        this.timeoutMs = Math.max(500, timeoutMs);
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(this.timeoutMs);
        factory.setReadTimeout(this.timeoutMs);
        this.client = RestClient.builder().requestFactory(factory).build();
        this.executor = new ThreadPoolExecutor(1, 2, 60L, TimeUnit.SECONDS,
                new ArrayBlockingQueue<>(256),
                runnable -> {
                    Thread thread = new Thread(runnable, "route-judge");
                    thread.setDaemon(true);
                    return thread;
                });
    }

    /**
     * 异步抽样 canary 响应；比率来自 gatePolicyJson.qualitySampleRate 或全局默认。
     */
    public void maybeSample(InferenceRoute route, Long endpointId, String branch, String sessionId,
                            String prompt, String response) {
        if (route == null || !enabled() || !"canary".equals(branch)
                || isBlank(prompt) || isBlank(response)) {
            return;
        }
        try {
            if (!shouldSample(route.getGatePolicyJson())) {
                return;
            }
            executor.execute(() -> judge(route, endpointId, branch, sessionId, prompt, response));
        } catch (Exception ex) {
            log.debug("[ROUTE JUDGE] sample skipped route={} error={}", route.getId(), ex.getMessage());
        }
    }

    /** 执行业务规则（每个 canary 响应；规则未配置时跳过）。 */
    public void evaluateRules(InferenceRoute route, Long endpointId, String branch,
                              String sessionId, String content, String finishReason,
                              JsonNode toolCalls) {
        if (route == null || !"canary".equals(branch)) {
            return;
        }
        InferenceRouteRuleEngine.RuleResult result = ruleEngine.evaluate(
                route.getGatePolicyJson(), content, finishReason, toolCalls);
        if (!result.enabled()) {
            return;
        }
        save(route, endpointId, branch, sessionId, "rule", result.passed(),
                result.passed() ? 1.0 : 0.0, result.reason(), null, 0);
        log.info("[ROUTE RULE] route={} branch={} passed={} reason={}", route.getId(),
                branch, result.passed(), result.reason());
    }

    /** 判断是否抽样；包可见便于测试。 */
    boolean shouldSample(String gatePolicyJson) {
        double rate = defaultSampleRate;
        if (!isBlank(gatePolicyJson)) {
            try {
                rate = objectMapper.readTree(gatePolicyJson)
                        .path("qualitySampleRate").asDouble(rate);
            } catch (Exception ignored) {
                // 非法策略使用全局默认
            }
        }
        if (rate <= 0) {
            return false;
        }
        return rate >= 1 || ThreadLocalRandom.current().nextDouble() < rate;
    }

    private void judge(InferenceRoute route, Long endpointId, String branch, String sessionId,
                       String prompt, String response) {
        long start = System.currentTimeMillis();
        try {
            ObjectNode body = objectMapper.createObjectNode();
            body.put("model", judgeModel);
            body.put("temperature", 0);
            body.put("max_tokens", 128);
            ArrayNode messages = body.putArray("messages");
            messages.addObject().put("role", "system").put("content", RUBRIC);
            messages.addObject().put("role", "user").put("content",
                    "USER:\n" + truncate(prompt) + "\n\nRESPONSE:\n" + truncate(response));
            RestClient.RequestBodySpec spec = client.post().uri(judgeUrl())
                    .contentType(MediaType.APPLICATION_JSON);
            if (!judgeApiKey.isBlank()) {
                spec = spec.header("Authorization", "Bearer " + judgeApiKey);
            }
            String raw = spec.body(body.toString()).retrieve().body(String.class);
            JsonNode content = objectMapper.readTree(raw == null ? "{}" : raw)
                    .path("choices").path(0).path("message").path("content");
            JsonNode verdict = objectMapper.readTree(stripFences(content.asText("")));
            save(route, endpointId, branch, sessionId, "judge", 
                    verdict.path("pass").asBoolean(verdict.path("score").asDouble(0) >= 0.5),
                    verdict.path("score").asDouble(0), verdict.path("reason").asText(""),
                    judgeModel, System.currentTimeMillis() - start);
        } catch (Exception ex) {
            log.warn("[ROUTE JUDGE] call failed route={} error={}", route.getId(), ex.getMessage());
        }
    }

    private void save(InferenceRoute route, Long endpointId, String branch, String sessionId,
                      String source, boolean passed, double score, String reason,
                      String model, long latencyMs) {
        InferenceRouteQualitySample sample = new InferenceRouteQualitySample();
        sample.setTenantId(route.getTenantId());
        sample.setRouteId(route.getId());
        sample.setEndpointId(endpointId);
        sample.setBranch(branch);
        sample.setSessionId(sessionId);
        sample.setSource(source);
        sample.setPassed(passed);
        sample.setScore(score);
        sample.setReason(truncate(reason));
        sample.setJudgeModel(model);
        sample.setLatencyMs(latencyMs);
        sampleRepository.save(sample);
        log.info("[ROUTE QUALITY] source={} route={} branch={} passed={} score={} latencyMs={}",
                source, route.getId(), branch, passed, score, latencyMs);
    }

    /** 查询窗口内指定来源的抽样汇总。 */
    public InferenceRouteQualitySampleRepository.Summary summary(Long routeId, String window,
                                                                  String source) {
        InferenceRoute route = routeService.get(routeId);
        long minutes = "5m".equals(window) ? 5 : "1h".equals(window) ? 60 : 15;
        return sampleRepository.summary(route.getTenantId(), route.getId(), source,
                OffsetDateTime.now().minusMinutes(minutes));
    }

    private boolean enabled() {
        return !judgeUri.isBlank() && !judgeModel.isBlank();
    }

    private String judgeUrl() {
        String base = judgeUri.endsWith("/")
                ? judgeUri.substring(0, judgeUri.length() - 1) : judgeUri;
        return base + "/chat/completions";
    }

    private static String stripFences(String value) {
        String text = value == null ? "" : value.trim();
        if (text.startsWith("```")) {
            int first = text.indexOf('\n');
            int last = text.lastIndexOf("```");
            if (first >= 0 && last > first) {
                text = text.substring(first + 1, last).trim();
            }
        }
        return text;
    }

    private static String truncate(String value) {
        String text = value == null ? "" : value;
        return text.length() <= MAX_TEXT_CHARS ? text : text.substring(0, MAX_TEXT_CHARS);
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    /** 应用关闭时停止 judge 线程。 */
    @PreDestroy
    public void shutdown() {
        executor.shutdownNow();
    }
}
