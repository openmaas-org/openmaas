/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.training.app.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.time.OffsetDateTime;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 训练运行时内存存储：实时阶段/进度/指标点/日志（M0 单实例内存版）。
 *
 * <p>分层：app。key=taskId；指标点上限 {@link #MAX_POINTS}，日志上限 {@link #MAX_LOGS}，
 * 超出保留尾部（满足 5000+ 数据点不卡顿与日志截断）。</p>
 */
@Component
public class TrainingRuntimeStore {

    /** 指标点上限。 */
    private static final int MAX_POINTS = 6000;
    /** 日志行上限。 */
    private static final int MAX_LOGS = 1000;
    private static final Logger log = LoggerFactory.getLogger(TrainingRuntimeStore.class);

    private final Map<String, RuntimeState> states = new ConcurrentHashMap<>();
    private final StringRedisTemplate redis;
    private final ObjectMapper objectMapper;
    private final long metricsTtlSeconds;

    /** 测试/降级用无 Redis 构造。 */
    public TrainingRuntimeStore() {
        this(null, null, 604800L);
    }

    /** Redis 持久化构造：Redis 不可用时自动降级为纯内存。 */
    @Autowired
    public TrainingRuntimeStore(@Autowired(required = false) StringRedisTemplate redis,
                                @Autowired(required = false) ObjectMapper objectMapper,
                                @Value("${maas.training.runtime.metrics-ttl-seconds:604800}") long metricsTtlSeconds) {
        this.redis = redis;
        this.objectMapper = objectMapper;
        this.metricsTtlSeconds = metricsTtlSeconds <= 0 ? 604800L : metricsTtlSeconds;
    }

    /**
     * 记录一次进度上报。
     *
     * @param taskId   任务 ID
     * @param phase    阶段
     * @param progress 总进度 0-100
     * @param step     当前 step，可空
     * @param total    总 step，可空
     * @param metrics  指标（loss/learningRate/gradNorm/epoch/elapsedSeconds/etaSeconds），可空
     * @return 本次新增/更新的指标点；未产生指标点时为空
     */
    public MetricPoint onProgress(String taskId, String phase, int progress, Long step,
                                  Long total, Map<String, Object> metrics) {
        RuntimeState state = state(taskId);
        MetricPoint persisted = null;
        synchronized (state) {
            state.phase = phase;
            state.progress = progress;
            state.step = step;
            state.total = total;
            state.metrics = metrics;
            if (metrics != null && hasNumericMetric(metrics)) {
                long key;
                if (step != null && step > 0) {
                    key = step;
                } else {
                    long last = state.points.isEmpty() ? 0L : state.points.lastKey();
                    key = Math.max(last + 1, ++state.syntheticStep);
                }
                state.syntheticStep = key;
                MetricPoint previous = state.points.get(key);
                persisted = new MetricPoint(
                        key,
                        firstNonNull(asDouble(metrics.get("epoch")), previous == null ? null : previous.epoch()),
                        firstNonNull(asDouble(metrics.get("loss")), previous == null ? null : previous.loss()),
                        firstNonNull(asDouble(metrics.get("learningRate")),
                                previous == null ? null : previous.learningRate()),
                        firstNonNull(asDouble(metrics.get("gradNorm")),
                                previous == null ? null : previous.gradNorm()));
                state.points.put(key, persisted);
                while (state.points.size() > MAX_POINTS) {
                    state.points.pollFirstEntry();
                }
            }
            persistMeta(taskId, state);
        }
        if (persisted != null) {
            persistPoint(taskId, persisted);
        }
        return persisted;
    }

    /**
     * 记录一行日志。
     *
     * @param taskId  任务 ID
     * @param level   级别
     * @param message 内容
     */
    public void onLog(String taskId, String level, String message) {
        RuntimeState state = state(taskId);
        synchronized (state) {
            state.logs.addLast(new LogLine(OffsetDateTime.now(), level, message));
            while (state.logs.size() > MAX_LOGS) {
                state.logs.removeFirst();
            }
        }
    }

    /**
     * 快照。
     *
     * @param taskId 任务 ID
     * @return 快照，无则空
     */
    public Optional<Snapshot> snapshot(String taskId) {
        RuntimeState state = states.get(taskId);
        if (state == null || state.points.isEmpty()) {
            RuntimeState loaded = state(taskId);
            loadFromRedis(taskId, loaded);
            state = loaded;
        }
        synchronized (state) {
            return Optional.of(new Snapshot(state.phase, state.progress, state.step, state.total,
                    state.metrics, new ArrayList<>(state.points.values()), new ArrayList<>(state.logs)));
        }
    }

    /** 清理（任务终态）。 */
    public void clear(String taskId) {
        states.remove(taskId);
    }

    private RuntimeState state(String taskId) {
        return states.computeIfAbsent(taskId, key -> new RuntimeState());
    }

    private String pointsKey(String taskId) {
        return "maas:train:runtime:" + taskId + ":points";
    }

    private String orderKey(String taskId) {
        return "maas:train:runtime:" + taskId + ":order";
    }

    private String metaKey(String taskId) {
        return "maas:train:runtime:" + taskId + ":meta";
    }

    /** 持久化单个指标点（Redis 不可用时静默降级）。 */
    private void persistPoint(String taskId, MetricPoint point) {
        if (redis == null || objectMapper == null) {
            return;
        }
        try {
            String points = pointsKey(taskId);
            String order = orderKey(taskId);
            redis.opsForHash().put(points, String.valueOf(point.step()),
                    objectMapper.writeValueAsString(point));
            redis.opsForZSet().add(order, String.valueOf(point.step()), point.step());
            Long size = redis.opsForZSet().zCard(order);
            if (size != null && size > MAX_POINTS) {
                long removeCount = size - MAX_POINTS;
                Set<String> old = redis.opsForZSet().range(order, 0, removeCount - 1);
                if (old != null && !old.isEmpty()) {
                    redis.opsForHash().delete(points, old.toArray());
                }
                redis.opsForZSet().removeRange(order, 0, removeCount - 1);
            }
            redis.expire(points, java.time.Duration.ofSeconds(metricsTtlSeconds));
            redis.expire(order, java.time.Duration.ofSeconds(metricsTtlSeconds));
        } catch (Exception ex) {  // noqa: BLE001 - 持久化失败降级内存
            log.debug("[RUNTIME METRICS] persist point failed task={}: {}", taskId, ex.getMessage());
        }
    }

    /** 持久化最新阶段/进度/指标（用于服务重启后恢复视图）。 */
    private void persistMeta(String taskId, RuntimeState state) {
        if (redis == null || objectMapper == null) {
            return;
        }
        try {
            String key = metaKey(taskId);
            Map<String, String> meta = new LinkedHashMap<>();
            if (state.phase != null) meta.put("phase", state.phase);
            meta.put("progress", String.valueOf(state.progress));
            if (state.step != null) meta.put("step", String.valueOf(state.step));
            if (state.total != null) meta.put("total", String.valueOf(state.total));
            if (state.metrics != null) {
                meta.put("metrics", objectMapper.writeValueAsString(state.metrics));
            }
            meta.put("updatedAt", OffsetDateTime.now().toString());
            redis.opsForHash().putAll(key, meta);
            redis.expire(key, java.time.Duration.ofSeconds(metricsTtlSeconds));
        } catch (Exception ex) {  // noqa: BLE001 - 持久化失败降级内存
            log.debug("[RUNTIME METRICS] persist meta failed task={}: {}", taskId, ex.getMessage());
        }
    }

    /** 服务重启后从 Redis 恢复指标点与最新元数据。 */
    private void loadFromRedis(String taskId, RuntimeState state) {
        if (redis == null || objectMapper == null) {
            return;
        }
        try {
            Map<Object, Object> meta = redis.opsForHash().entries(metaKey(taskId));
            if (!meta.isEmpty()) {
                state.phase = text(meta.get("phase"));
                state.progress = intValue(meta.get("progress"), 0);
                state.step = longValue(meta.get("step"));
                state.total = longValue(meta.get("total"));
                String metrics = text(meta.get("metrics"));
                if (metrics != null) {
                    state.metrics = objectMapper.readValue(metrics,
                            new com.fasterxml.jackson.core.type.TypeReference<Map<String, Object>>() {
                            });
                }
            }
            Set<String> steps = redis.opsForZSet().range(orderKey(taskId), 0, -1);
            if (steps == null || steps.isEmpty()) {
                return;
            }
            for (String step : steps) {
                Object raw = redis.opsForHash().get(pointsKey(taskId), step);
                if (raw == null) {
                    continue;
                }
                JsonNode n = objectMapper.readTree(String.valueOf(raw));
                MetricPoint point = new MetricPoint(
                        n.path("step").asLong(), doubleValue(n, "epoch"), doubleValue(n, "loss"),
                        doubleValue(n, "learningRate"), doubleValue(n, "gradNorm"));
                state.points.put(point.step(), point);
            }
            while (state.points.size() > MAX_POINTS) {
                state.points.pollFirstEntry();
            }
        } catch (Exception ex) {  // noqa: BLE001 - Redis 异常时使用内存/空快照
            log.debug("[RUNTIME METRICS] load failed task={}: {}", taskId, ex.getMessage());
        }
    }

    private static String text(Object value) {
        return value == null ? null : String.valueOf(value);
    }

    private static int intValue(Object value, int fallback) {
        try {
            return value == null ? fallback : Integer.parseInt(String.valueOf(value));
        } catch (NumberFormatException ex) {
            return fallback;
        }
    }

    private static Long longValue(Object value) {
        try {
            return value == null ? null : Long.parseLong(String.valueOf(value));
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    private static Double doubleValue(JsonNode node, String field) {
        return node.hasNonNull(field) && node.path(field).isNumber() ? node.path(field).asDouble() : null;
    }

    private static Double asDouble(Object value) {
        return value instanceof Number number ? number.doubleValue() : null;
    }

    private static Double firstNonNull(Double value, Double fallback) {
        return value == null ? fallback : value;
    }

    /** 是否包含任一数值型训练指标。 */
    private static boolean hasNumericMetric(Map<String, Object> metrics) {
        return metrics.containsKey("loss") || metrics.containsKey("learningRate")
                || metrics.containsKey("gradNorm");
    }

    /** 运行时快照。 */
    public record Snapshot(String phase, int progress, Long step, Long total,
                           Map<String, Object> metrics, java.util.List<MetricPoint> points,
                           java.util.List<LogLine> logs) {
    }

    /** 指标点。 */
    public record MetricPoint(long step, Double epoch, Double loss, Double learningRate,
                              Double gradNorm) {
    }

    /** 日志行。 */
    public record LogLine(OffsetDateTime time, String level, String message) {
    }

    /** 内部可变状态。 */
    private static final class RuntimeState {
        private String phase;
        private int progress;
        private Long step;
        private Long total;
        private Map<String, Object> metrics;
        private long syntheticStep = 0L;
        private final TreeMap<Long, MetricPoint> points = new TreeMap<>();
        private final Deque<LogLine> logs = new ArrayDeque<>();
    }
}
