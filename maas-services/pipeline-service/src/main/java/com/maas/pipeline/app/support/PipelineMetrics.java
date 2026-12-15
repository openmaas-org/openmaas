/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.pipeline.app.support;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 流水线运行指标。
 *
 * <p>分层：app/support。暴露运行终态、阶段失败、租约事件。</p>
 */
@Component
public class PipelineMetrics {

    private final MeterRegistry registry;
    private final Map<String, Counter> counters = new ConcurrentHashMap<>();

    public PipelineMetrics(MeterRegistry registry) {
        this.registry = registry;
    }

    /** 运行终态。 */
    public void terminal(String status) {
        counter("maas_pipeline_runs_total", "status", status).increment();
    }

    /** 阶段失败。 */
    public void stageFailed(String stage) {
        counter("maas_pipeline_stage_failed_total", "stage", stage).increment();
    }

    /** 租约接管。 */
    public void leaseReclaimed() {
        counter("maas_pipeline_lease_reclaimed_total").increment();
    }

    private Counter counter(String name, String... tags) {
        String key = name + ":" + String.join(":", tags);
        return counters.computeIfAbsent(key, ignored -> {
            Counter.Builder builder = Counter.builder(name);
            for (int i = 0; i + 1 < tags.length; i += 2) {
                builder.tag(tags[i], tags[i + 1]);
            }
            return builder.register(registry);
        });
    }
}
