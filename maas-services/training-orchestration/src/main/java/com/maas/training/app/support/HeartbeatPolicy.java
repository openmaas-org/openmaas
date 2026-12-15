/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.training.app.support;

import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 作业静默超时策略（ADR-0009 P4/运营调优）：默认 + 按相位差异化 + 钳制。
 *
 * <p>分层：app/support。规则：非正值回退默认；结果钳制到 [{@code minSeconds}, {@code maxSeconds}]。</p>
 */
@Component
@ConfigurationProperties(prefix = "maas.training.heartbeat")
public class HeartbeatPolicy {

    private static final Logger log = LoggerFactory.getLogger(HeartbeatPolicy.class);

    /** 兜底默认（秒）。 */
    public static final long FALLBACK_SECONDS = 900;

    /** 默认静默超时（秒）。 */
    private long defaultSeconds = FALLBACK_SECONDS;

    /** 相位 → 超时秒数。 */
    private Map<String, Long> phases = new LinkedHashMap<>();

    /** 允许的最小值（秒）。 */
    private long minSeconds = 60;

    /** 允许的最大值（秒，默认 24h）。 */
    private long maxSeconds = 86400;

    /**
     * 指定相位的静默超时（经钳制）。
     *
     * @param phase 相位（可空）
     * @return 超时时长
     */
    public Duration timeout(String phase) {
        return Duration.ofSeconds(timeoutSeconds(null, phase));
    }

    /**
     * 指定相位/作业覆盖的静默超时（经钳制）。
     *
     * @param overrideSeconds 作业级覆盖（可空/非正=忽略）
     * @param phase           相位（可空）
     * @return 秒数
     */
    public long timeoutSeconds(Integer overrideSeconds, String phase) {
        long value;
        if (overrideSeconds != null && overrideSeconds > 0) {
            value = overrideSeconds;
        } else {
            Long phaseValue = phase == null ? null : phases.get(phase);
            value = phaseValue == null || phaseValue <= 0 ? defaultSeconds : phaseValue;
        }
        return clamp(value);
    }

    /** 钳制到 [min,max]；非正回退默认。 */
    private long clamp(long value) {
        long v = value <= 0 ? (defaultSeconds <= 0 ? FALLBACK_SECONDS : defaultSeconds) : value;
        long lo = Math.max(1, minSeconds);
        long hi = Math.max(lo, maxSeconds <= 0 ? 86400 : maxSeconds);
        return Math.max(lo, Math.min(hi, v));
    }

    /** 启动时打印生效阈值，便于运维核对。 */
    @PostConstruct
    public void logEffective() {
        log.info("[JOB HEARTBEAT] effective policy default={}s phases={} range=[{},{}]s",
                clamp(defaultSeconds), effectivePhases(), minSeconds, maxSeconds);
    }

    /** 生效的相位阈值（含默认），供运维查看。 */
    public Map<String, Long> effectivePhases() {
        Map<String, Long> result = new LinkedHashMap<>();
        result.put("default", clamp(defaultSeconds));
        phases.forEach((k, v) -> result.put(k, clamp(v == null ? defaultSeconds : v)));
        return result;
    }

    public long getDefaultSeconds() {
        return defaultSeconds;
    }

    public void setDefaultSeconds(long defaultSeconds) {
        this.defaultSeconds = defaultSeconds;
    }

    public Map<String, Long> getPhases() {
        return phases;
    }

    public void setPhases(Map<String, Long> phases) {
        this.phases = phases;
    }

    public long getMinSeconds() {
        return minSeconds;
    }

    public void setMinSeconds(long minSeconds) {
        this.minSeconds = minSeconds;
    }

    public long getMaxSeconds() {
        return maxSeconds;
    }

    public void setMaxSeconds(long maxSeconds) {
        this.maxSeconds = maxSeconds;
    }
}
