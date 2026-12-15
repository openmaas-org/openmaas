/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.serving.app.service;

import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 端点级请求统计（内存最近窗口）。
 *
 * <p>分层：app。重启后丢失；仅用于运维观察，不作为计费/审计依据。</p>
 */
@Service
public class InferenceStatsService {

    /** 内存保留窗口。 */
    private static final Duration RETENTION = Duration.ofHours(24);
    /** 单端点最大样本数。 */
    private static final int MAX_SAMPLES = 5000;

    /** 端点 ID → 统计。 */
    private final ConcurrentHashMap<Long, EndpointStats> all = new ConcurrentHashMap<>();

    /** 请求开始（并发计数）。 */
    public void beginRequest(Long endpointId) {
        stats(endpointId).begin();
    }

    /** 请求结束（并发计数）。 */
    public void endRequest(Long endpointId) {
        stats(endpointId).end();
    }

    /**
     * 记录一次请求。
     *
     * @param endpointId       端点 ID
     * @param latencyMs        总耗时毫秒
     * @param success           是否成功
     * @param promptTokens      prompt token 数
     * @param completionTokens  completion token 数
     * @param ttftMs           首 token 耗时毫秒；非流式为 0
     */
    public void recordRequest(Long endpointId, long latencyMs, boolean success,
                              int promptTokens, int completionTokens, long ttftMs) {
        stats(endpointId).record(latencyMs, ttftMs, success, promptTokens, completionTokens);
    }

    /** 记录一次 cold 自动唤醒。 */
    public void recordColdWake(Long endpointId) {
        stats(endpointId).wake();
    }

    /**
     * 查询窗口统计。
     *
     * @param endpointId 端点 ID
     * @param window     1h/6h/24h/all
     * @return 统计快照
     */
    public StatsSnapshot snapshot(Long endpointId, String window) {
        String normalized = normalizeWindow(window);
        return stats(endpointId).snapshot(normalized, durationOf(normalized));
    }

    /**
     * 查询窗口趋势序列。
     *
     * @param endpointId 端点 ID
     * @param window     1h/6h/24h/all
     * @return 序列快照
     */
    public SeriesSnapshot series(Long endpointId, String window) {
        String normalized = normalizeWindow(window);
        return stats(endpointId).series(normalized, durationOf(normalized), bucketSecondsOf(normalized));
    }

    private EndpointStats stats(Long endpointId) {
        return all.computeIfAbsent(endpointId, key -> new EndpointStats());
    }

    private String normalizeWindow(String window) {
        if (window == null || window.isBlank()) {
            return "1h";
        }
        String value = window.toLowerCase(Locale.ROOT);
        return switch (value) {
            case "5m", "15m", "6h", "24h", "all", "1h" -> value;
            default -> "1h";
        };
    }

    private Duration durationOf(String window) {
        return switch (window) {
            case "5m" -> Duration.ofMinutes(5);
            case "15m" -> Duration.ofMinutes(15);
            case "6h" -> Duration.ofHours(6);
            case "24h", "all" -> RETENTION;
            default -> Duration.ofHours(1);
        };
    }

    private int bucketSecondsOf(String window) {
        return switch (window) {
            case "5m" -> 30;
            case "15m" -> 60;
            case "6h" -> 300;
            case "24h", "all" -> 900;
            default -> 60;
        };
    }

    /** 统计快照。 */
    public record StatsSnapshot(
            String window,
            int requests,
            int errors,
            double errorRate,
            long p50LatencyMs,
            long p95LatencyMs,
            long p50TtftMs,
            long p95TtftMs,
            long promptTokens,
            long completionTokens,
            int currentConcurrency,
            int maxConcurrency,
            int coldWakes,
            double tokensPerSecond) {
    }

    /** 趋势序列。 */
    public record SeriesSnapshot(String window, int bucketSeconds, List<SeriesPoint> points) {
    }

    /** 单桶统计点。 */
    public record SeriesPoint(
            OffsetDateTime time,
            int requests,
            int errors,
            long p50LatencyMs,
            long p95LatencyMs,
            long p50TtftMs,
            long p95TtftMs,
            long promptTokens,
            long completionTokens) {
    }

    private record Sample(OffsetDateTime at, long latencyMs, long ttftMs, boolean success,
                          int promptTokens, int completionTokens) {
    }

    private static final class EndpointStats {
        /** 请求样本。 */
        private final Deque<Sample> samples = new ArrayDeque<>();
        /** cold 唤醒时间。 */
        private final Deque<OffsetDateTime> wakes = new ArrayDeque<>();
        /** 当前并发。 */
        private int current;
        /** 启动以来最大并发。 */
        private int max;

        synchronized void begin() {
            current++;
            max = Math.max(max, current);
        }

        synchronized void end() {
            current = Math.max(0, current - 1);
        }

        synchronized void record(long latencyMs, long ttftMs, boolean success,
                                 int promptTokens, int completionTokens) {
            OffsetDateTime now = OffsetDateTime.now();
            samples.addLast(new Sample(now, Math.max(0, latencyMs), Math.max(0, ttftMs), success,
                    Math.max(0, promptTokens), Math.max(0, completionTokens)));
            trim(now);
        }

        synchronized void wake() {
            OffsetDateTime now = OffsetDateTime.now();
            wakes.addLast(now);
            trim(now);
        }

        synchronized StatsSnapshot snapshot(String window, Duration duration) {
            OffsetDateTime cutoff = OffsetDateTime.now().minus(duration);
            List<Sample> windowSamples = samples.stream()
                    .filter(sample -> !sample.at().isBefore(cutoff)).toList();
            List<Long> latencies = sorted(windowSamples.stream().map(Sample::latencyMs).toList());
            List<Long> ttfts = sorted(windowSamples.stream().map(Sample::ttftMs)
                    .filter(value -> value > 0).toList());
            int requests = windowSamples.size();
            int errors = (int) windowSamples.stream().filter(sample -> !sample.success()).count();
            long promptTokens = windowSamples.stream().mapToLong(Sample::promptTokens).sum();
            long completionTokens = windowSamples.stream().mapToLong(Sample::completionTokens).sum();
            int coldWakes = (int) wakes.stream().filter(time -> !time.isBefore(cutoff)).count();
            long totalLatencyMs = windowSamples.stream().mapToLong(Sample::latencyMs).sum();
            double tokensPerSecond = totalLatencyMs > 0
                    ? Math.round(completionTokens * 1000.0 / totalLatencyMs * 100.0) / 100.0 : 0;
            return new StatsSnapshot(window, requests, errors,
                    requests == 0 ? 0 : errors * 100.0 / requests,
                    percentile(latencies, 50), percentile(latencies, 95),
                    percentile(ttfts, 50), percentile(ttfts, 95),
                    promptTokens, completionTokens, current, max, coldWakes, tokensPerSecond);
        }

        synchronized SeriesSnapshot series(String window, Duration duration, int bucketSeconds) {
            long bucketMs = bucketSeconds * 1000L;
            long nowMs = Instant.now().toEpochMilli();
            long startMs = nowMs - duration.toMillis();
            startMs -= startMs % bucketMs;
            Map<Long, List<Sample>> buckets = new HashMap<>();
            for (Sample sample : samples) {
                long at = sample.at().toInstant().toEpochMilli();
                if (at < startMs || at > nowMs) continue;
                buckets.computeIfAbsent(at - (at % bucketMs), key -> new ArrayList<>()).add(sample);
            }
            List<SeriesPoint> points = new ArrayList<>();
            ZoneId zone = ZoneId.systemDefault();
            for (long start = startMs; start <= nowMs; start += bucketMs) {
                List<Sample> bucket = buckets.getOrDefault(start, List.of());
                List<Long> latencies = sorted(bucket.stream().map(Sample::latencyMs).toList());
                List<Long> ttfts = sorted(bucket.stream().map(Sample::ttftMs)
                        .filter(value -> value > 0).toList());
                points.add(new SeriesPoint(
                        OffsetDateTime.ofInstant(Instant.ofEpochMilli(start), zone),
                        bucket.size(),
                        (int) bucket.stream().filter(sample -> !sample.success()).count(),
                        percentile(latencies, 50), percentile(latencies, 95),
                        percentile(ttfts, 50), percentile(ttfts, 95),
                        bucket.stream().mapToLong(Sample::promptTokens).sum(),
                        bucket.stream().mapToLong(Sample::completionTokens).sum()));
            }
            return new SeriesSnapshot(window, bucketSeconds, points);
        }

        private void trim(OffsetDateTime now) {
            OffsetDateTime cutoff = now.minus(RETENTION);
            while (!samples.isEmpty() && samples.peekFirst().at().isBefore(cutoff)) {
                samples.removeFirst();
            }
            while (samples.size() > MAX_SAMPLES) {
                samples.removeFirst();
            }
            while (!wakes.isEmpty() && wakes.peekFirst().isBefore(cutoff)) {
                wakes.removeFirst();
            }
        }

        private List<Long> sorted(List<Long> values) {
            List<Long> result = new ArrayList<>(values);
            result.sort(Comparator.naturalOrder());
            return result;
        }

        private long percentile(List<Long> sorted, int percent) {
            if (sorted.isEmpty()) {
                return 0;
            }
            int index = (int) Math.ceil(sorted.size() * percent / 100.0) - 1;
            return sorted.get(Math.max(0, Math.min(index, sorted.size() - 1)));
        }
    }
}
