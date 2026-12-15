/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.serving.app.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.maas.serving.domain.entity.InferenceRoute;
import com.maas.serving.domain.repository.InferenceRouteQualitySampleRepository;
import com.maas.serving.domain.repository.InferenceRouteRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.OffsetDateTime;

/**
 * Canary 自动回滚调度：错误率/P95 超阈值且样本足够时切回 stable。
 *
 * <p>分层：app。默认开启；冷却期避免手动调权后立即误判。</p>
 */
@Service
public class InferenceRouteRollbackScheduler {

    private static final Logger log = LoggerFactory.getLogger(InferenceRouteRollbackScheduler.class);
    private static final String WINDOW = "15m";

    private final InferenceRouteRepository routeRepository;
    private final InferenceRouteService routeService;
    private final InferenceStatsService statsService;
    private final InferenceRouteQualitySampleRepository qualityRepository;
    private final ObjectMapper objectMapper;
    private final boolean enabled;

    public InferenceRouteRollbackScheduler(InferenceRouteRepository routeRepository,
                                            InferenceRouteService routeService,
                                            InferenceStatsService statsService,
                                            InferenceRouteQualitySampleRepository qualityRepository,
                                            ObjectMapper objectMapper,
                                            @Value("${maas.serving.route.rollback.enabled:true}")
                                            boolean enabled) {
        this.routeRepository = routeRepository;
        this.routeService = routeService;
        this.statsService = statsService;
        this.qualityRepository = qualityRepository;
        this.objectMapper = objectMapper;
        this.enabled = enabled;
    }

    /** 周期扫描活跃 canary 路由。 */
    @Scheduled(initialDelayString = "${maas.serving.route.rollback.initial-delay-ms:15000}",
            fixedDelayString = "${maas.serving.route.rollback.scan-interval-ms:15000}")
    public void scan() {
        if (!enabled) {
            return;
        }
        for (InferenceRoute route : routeRepository.listActiveForRollback()) {
            try {
                evaluate(route, OffsetDateTime.now());
            } catch (Exception ex) {
                log.warn("[ROUTE ROLLBACK] route={} evaluate failed: {}", route.getId(), ex.getMessage());
            }
        }
    }

    /** 评估单条路由；包可见便于测试。 */
    void evaluate(InferenceRoute route, OffsetDateTime now) {
        Policy policy = parsePolicy(route.getGatePolicyJson());
        if (!policy.autoRollback()) {
            return;
        }
        if (route.getUpdatedAt() != null
                && now.isBefore(route.getUpdatedAt().plusSeconds(policy.cooldownSeconds()))) {
            return;
        }
        InferenceStatsService.StatsSnapshot canary = statsService.snapshot(
                route.getCanaryEndpointId(), WINDOW);
        if (canary.requests() < policy.minSamples()) {
            return;
        }
        InferenceStatsService.StatsSnapshot stable = statsService.snapshot(
                route.getStableEndpointId(), WINDOW);
        boolean errorBreach = canary.errorRate() > policy.errorRate();
        boolean latencyBreach = stable.p95LatencyMs() > 0
                && canary.p95LatencyMs() > stable.p95LatencyMs() * policy.p95Ratio();
        InferenceRouteQualitySampleRepository.Summary judge = qualityRepository.summary(
                route.getTenantId(), route.getId(), "judge", now.minusMinutes(15));
        InferenceRouteQualitySampleRepository.Summary rule = qualityRepository.summary(
                route.getTenantId(), route.getId(), "rule", now.minusMinutes(15));
        boolean qualityBreach = judge != null && judge.samples() >= policy.qualityMinSamples()
                && judge.failures() * 100.0 / judge.samples() > policy.qualityFailRate();
        boolean ruleBreach = rule != null && rule.samples() >= policy.ruleMinSamples()
                && rule.failures() * 100.0 / rule.samples() > policy.ruleFailRate();
        if (!errorBreach && !latencyBreach && !ruleBreach && !qualityBreach) {
            return;
        }
        String trigger = errorBreach ? "error_rate" : latencyBreach ? "p95_latency"
                : ruleBreach ? "rule" : "judge";
        String reason = switch (trigger) {
            case "error_rate" -> "canary errorRate=" + round(canary.errorRate())
                    + "% > " + policy.errorRate() + "%";
            case "p95_latency" -> "canary p95=" + canary.p95LatencyMs() + "ms > stable p95="
                    + stable.p95LatencyMs() + "ms x" + policy.p95Ratio();
            case "rule" -> "canary rule failRate=" + rate(rule)
                    + "% > " + policy.ruleFailRate() + "%";
            default -> "canary judge failRate=" + rate(judge)
                    + "% > " + policy.qualityFailRate() + "%";
        };
        routeService.autoRollback(route, reason,
                metricsJson(canary, stable, judge, rule, trigger));
    }

    private String metricsJson(InferenceStatsService.StatsSnapshot canary,
                               InferenceStatsService.StatsSnapshot stable,
                               InferenceRouteQualitySampleRepository.Summary judge,
                               InferenceRouteQualitySampleRepository.Summary rule,
                               String trigger) {
        ObjectNode root = objectMapper.createObjectNode();
        root.put("window", WINDOW);
        root.put("trigger", trigger);
        root.set("canary", snapshotNode(canary));
        root.set("stable", snapshotNode(stable));
        root.set("judge", summaryNode(judge));
        root.set("rule", summaryNode(rule));
        return root.toString();
    }

    private ObjectNode summaryNode(InferenceRouteQualitySampleRepository.Summary summary) {
        ObjectNode node = objectMapper.createObjectNode();
        if (summary != null) {
            node.put("samples", summary.samples());
            node.put("failures", summary.failures());
        }
        return node;
    }

    private static double rate(InferenceRouteQualitySampleRepository.Summary summary) {
        return summary == null || summary.samples() == 0 ? 0
                : round(summary.failures() * 100.0 / summary.samples());
    }

    private ObjectNode snapshotNode(InferenceStatsService.StatsSnapshot snapshot) {
        ObjectNode node = objectMapper.createObjectNode();
        node.put("requests", snapshot.requests());
        node.put("errors", snapshot.errors());
        node.put("errorRate", snapshot.errorRate());
        node.put("p95LatencyMs", snapshot.p95LatencyMs());
        node.put("p95TtftMs", snapshot.p95TtftMs());
        return node;
    }

    private Policy parsePolicy(String json) {
        if (json == null || json.isBlank()) {
            return Policy.DEFAULT;
        }
        try {
            JsonNode node = objectMapper.readTree(json);
            return new Policy(
                    node.path("autoRollback").asBoolean(true),
                    node.path("errorRate").asDouble(5.0),
                    node.path("p95Ratio").asDouble(1.5),
                    node.path("minSamples").asInt(20),
                    node.path("cooldownSeconds").asLong(300),
                    node.path("qualityMinSamples").asInt(5),
                    node.path("qualityFailRate").asDouble(20),
                    node.path("ruleMinSamples").asInt(5),
                    node.path("ruleFailRate").asDouble(20));
        } catch (Exception ex) {
            log.warn("[ROUTE ROLLBACK] invalid gatePolicyJson, use defaults: {}", ex.getMessage());
            return Policy.DEFAULT;
        }
    }

    private static double round(double value) {
        return Math.round(value * 10.0) / 10.0;
    }

    /** 回滚策略。 */
    record Policy(boolean autoRollback, double errorRate, double p95Ratio,
                  int minSamples, long cooldownSeconds, int qualityMinSamples,
                  double qualityFailRate, int ruleMinSamples, double ruleFailRate) {
        static final Policy DEFAULT = new Policy(true, 5.0, 1.5, 20, 300, 5, 20, 5, 20);
    }
}
