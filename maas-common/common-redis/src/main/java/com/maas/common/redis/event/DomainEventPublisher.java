/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.common.redis.event;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.maas.common.core.tenant.TenantContext;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 领域事件发布器：统一信封（eventId/topic/tenantId/data）→ Redis 频道。
 *
 * <p>分层：common-redis。eventId 单调递增，供 SSE {@code Last-Event-ID} 断线重放。</p>
 */
public class DomainEventPublisher {

    private static final AtomicLong SEQ = new AtomicLong();

    private final RedisEventBus bus;
    private final ObjectMapper objectMapper;
    private final String channel;

    public DomainEventPublisher(RedisEventBus bus, ObjectMapper objectMapper, String channel) {
        this.bus = bus;
        this.objectMapper = objectMapper;
        this.channel = channel;
    }

    /** 发布领域事件（租户取当前上下文）。 */
    public void publish(String topic, Map<String, Object> data) {
        publish(topic, TenantContext.getTenantId(), data);
    }

    /**
     * 发布领域事件（显式租户）。
     *
     * <p>内部事件摄入等无用户租户上下文的场景，使用任务所属租户，确保 SSE 过滤可命中。</p>
     *
     * @param topic    事件话题
     * @param tenantId 租户 ID
     * @param data     事件数据
     */
    public void publish(String topic, long tenantId, Map<String, Object> data) {
        try {
            Map<String, Object> envelope = new LinkedHashMap<>();
            envelope.put("eventId", nextEventId());
            envelope.put("topic", topic);
            envelope.put("tenantId", tenantId);
            envelope.put("data", data);
            bus.publish(channel, objectMapper.writeValueAsString(envelope));
        } catch (Exception ignored) {
            // 推送失败不影响主流程
        }
    }

    private static String nextEventId() {
        return System.currentTimeMillis() + "-" + SEQ.incrementAndGet();
    }
}
