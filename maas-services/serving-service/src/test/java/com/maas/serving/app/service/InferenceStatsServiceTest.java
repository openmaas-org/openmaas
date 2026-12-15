/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.serving.app.service;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** 端点请求统计：窗口、错误率、分位、并发与 cold 唤醒。 */
class InferenceStatsServiceTest {

    @Test
    void aggregatesRequestsAndConcurrency() {
        InferenceStatsService service = new InferenceStatsService();
        service.beginRequest(1L);
        service.beginRequest(1L);
        service.endRequest(1L);
        service.recordRequest(1L, 10, true, 2, 3, 4);
        service.recordRequest(1L, 20, false, 4, 5, 0);
        service.recordColdWake(1L);

        InferenceStatsService.StatsSnapshot snapshot = service.snapshot(1L, "1h");
        assertEquals("1h", snapshot.window());
        assertEquals(2, snapshot.requests());
        assertEquals(1, snapshot.errors());
        assertEquals(50.0, snapshot.errorRate());
        assertEquals(10, snapshot.p50LatencyMs());
        assertEquals(20, snapshot.p95LatencyMs());
        assertEquals(4, snapshot.p50TtftMs());
        assertEquals(4, snapshot.p95TtftMs());
        assertEquals(6, snapshot.promptTokens());
        assertEquals(8, snapshot.completionTokens());
        assertEquals(1, snapshot.currentConcurrency());
        assertEquals(2, snapshot.maxConcurrency());
        assertEquals(1, snapshot.coldWakes());
    }

    @Test
    void seriesBucketsAndFillsEmptyPoints() {
        InferenceStatsService service = new InferenceStatsService();
        service.recordRequest(3L, 10, true, 1, 2, 3);
        InferenceStatsService.SeriesSnapshot series = service.series(3L, "1h");
        assertEquals("1h", series.window());
        assertEquals(60, series.bucketSeconds());
        org.junit.jupiter.api.Assertions.assertTrue(series.points().size() >= 60);
    }

    @Test
    void unknownWindowFallsBackToOneHour() {
        InferenceStatsService service = new InferenceStatsService();
        assertEquals("1h", service.snapshot(2L, "bad").window());
    }
}
