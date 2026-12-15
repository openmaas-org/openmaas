/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.node.app.support;

import com.maas.common.runtime.ws.TolerantComponentStatusListDeserializer;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

/**
 * WS 接入容错指标：无效/解析失败消息计数 + 被跳过的畸形组件计数。
 *
 * <p>无 MeterRegistry（未启用 actuator metrics）时静默降级，不影响业务。</p>
 */
@Component
public class NodeWsMetrics {

    private final Counter invalidMessages;

    public NodeWsMetrics(ObjectProvider<MeterRegistry> registryProvider) {
        MeterRegistry registry = registryProvider.getIfAvailable();
        this.invalidMessages = registry == null ? null
                : Counter.builder("maas_node_ws_invalid_messages_total")
                        .description("被丢弃/解析失败的 node-agent WS 消息数")
                        .register(registry);
        if (registry != null) {
            Gauge.builder("maas_node_ws_components_skipped_total",
                            TolerantComponentStatusListDeserializer::skippedTotal)
                    .description("被跳过的畸形组件条目数")
                    .register(registry);
        }
    }

    /** 记录一条无效 WS 消息。 */
    public void invalid() {
        if (invalidMessages != null) {
            invalidMessages.increment();
        }
    }
}
