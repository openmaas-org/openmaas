/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.serving.app.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.maas.serving.domain.entity.InferenceRoute;
import com.maas.serving.domain.repository.InferenceRouteQualitySampleRepository;
import com.maas.serving.domain.repository.InferenceRouteRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.OffsetDateTime;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Canary 自动回滚判定测试。
 */
class InferenceRouteRollbackSchedulerTest {

    private final InferenceRouteRepository routeRepository = mock(InferenceRouteRepository.class);
    private final InferenceRouteService routeService = mock(InferenceRouteService.class);
    private final InferenceStatsService statsService = mock(InferenceStatsService.class);
    private final InferenceRouteQualitySampleRepository qualityRepository =
            mock(InferenceRouteQualitySampleRepository.class);
    private final InferenceRouteRollbackScheduler scheduler = new InferenceRouteRollbackScheduler(
            routeRepository, routeService, statsService, qualityRepository,
            new ObjectMapper(), true);

    @BeforeEach
    void noQualitySamples() {
        when(qualityRepository.summary(any(), any(), anyString(), any()))
                .thenReturn(new InferenceRouteQualitySampleRepository.Summary(0, 0));
    }

    @Test
    void errorRateBreachRollsBack() {
        InferenceRoute route = route("{\"minSamples\":10,\"errorRate\":5,\"cooldownSeconds\":0}");
        when(statsService.snapshot(20L, "15m")).thenReturn(stats(20, 4, 20.0, 100));
        when(statsService.snapshot(10L, "15m")).thenReturn(stats(20, 0, 0, 100));

        scheduler.evaluate(route, OffsetDateTime.now());

        verify(routeService).autoRollback(any(), contains("errorRate"), anyString());
    }

    @Test
    void latencyBreachRollsBack() {
        InferenceRoute route = route("{\"minSamples\":10,\"errorRate\":5,\"cooldownSeconds\":0}");
        when(statsService.snapshot(20L, "15m")).thenReturn(stats(20, 0, 0, 300));
        when(statsService.snapshot(10L, "15m")).thenReturn(stats(20, 0, 0, 100));

        scheduler.evaluate(route, OffsetDateTime.now());

        verify(routeService).autoRollback(any(), contains("p95"), anyString());
    }

    @Test
    void insufficientSamplesDoesNotRollback() {
        InferenceRoute route = route("{\"minSamples\":10,\"errorRate\":5,\"cooldownSeconds\":0}");
        when(statsService.snapshot(20L, "15m")).thenReturn(stats(5, 5, 100.0, 100));

        scheduler.evaluate(route, OffsetDateTime.now());

        verify(routeService, never()).autoRollback(any(), anyString(), anyString());
    }

    @Test
    void qualityFailureRateRollsBack() {
        InferenceRoute route = route("{\"minSamples\":10,\"qualityMinSamples\":5,"
                + "\"qualityFailRate\":20,\"cooldownSeconds\":0}");
        when(statsService.snapshot(20L, "15m")).thenReturn(stats(20, 0, 0, 100));
        when(statsService.snapshot(10L, "15m")).thenReturn(stats(20, 0, 0, 100));
        when(qualityRepository.summary(any(), any(), eq("judge"), any()))
                .thenReturn(new InferenceRouteQualitySampleRepository.Summary(10, 5));
        when(qualityRepository.summary(any(), any(), eq("rule"), any()))
                .thenReturn(new InferenceRouteQualitySampleRepository.Summary(0, 0));

        scheduler.evaluate(route, OffsetDateTime.now());

        verify(routeService).autoRollback(any(), contains("judge failRate"), anyString());
    }

    @Test
    void ruleFailureRateRollsBack() {
        InferenceRoute route = route("{\"minSamples\":10,\"ruleMinSamples\":5,"
                + "\"ruleFailRate\":20,\"qualityMinSamples\":100,\"cooldownSeconds\":0}");
        when(statsService.snapshot(20L, "15m")).thenReturn(stats(20, 0, 0, 100));
        when(statsService.snapshot(10L, "15m")).thenReturn(stats(20, 0, 0, 100));
        when(qualityRepository.summary(any(), any(), eq("judge"), any()))
                .thenReturn(new InferenceRouteQualitySampleRepository.Summary(0, 0));
        when(qualityRepository.summary(any(), any(), eq("rule"), any()))
                .thenReturn(new InferenceRouteQualitySampleRepository.Summary(10, 5));

        scheduler.evaluate(route, OffsetDateTime.now());

        verify(routeService).autoRollback(any(), contains("rule failRate"), anyString());
    }

    @Test
    void cooldownSkipsEvaluation() {
        InferenceRoute route = route("{\"minSamples\":10,\"errorRate\":5,\"cooldownSeconds\":300}");
        route.setUpdatedAt(OffsetDateTime.now());

        scheduler.evaluate(route, OffsetDateTime.now());

        verify(routeService, never()).autoRollback(any(), anyString(), anyString());
    }

    private static InferenceRoute route(String policy) {
        InferenceRoute route = new InferenceRoute();
        route.setId(1L);
        route.setTenantId(0L);
        route.setStableEndpointId(10L);
        route.setCanaryEndpointId(20L);
        route.setCanaryWeight(20);
        route.setStatus("canary");
        route.setGatePolicyJson(policy);
        route.setUpdatedAt(OffsetDateTime.now().minusHours(1));
        return route;
    }

    private static InferenceStatsService.StatsSnapshot stats(int requests, int errors,
                                                              double errorRate, long p95) {
        return new InferenceStatsService.StatsSnapshot("15m", requests, errors, errorRate,
                p95, p95, p95, p95, 0, 0, 0, 0, 0, 0);
    }
}
