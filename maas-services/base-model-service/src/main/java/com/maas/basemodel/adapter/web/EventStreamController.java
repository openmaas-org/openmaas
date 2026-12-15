/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.basemodel.adapter.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.maas.common.core.tenant.TenantContext;
import com.maas.common.redis.event.RedisEventBus;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.Deque;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArraySet;
import java.util.stream.Collectors;

/**
 * SSE 事件流：将 Redis Pub/Sub 领域事件推送给前端（按租户/话题过滤）。
 *
 * <p>分层：adapter/web。鉴权由网关 JWT 完成；连接携带 {@code X-Tenant-Id}。</p>
 */
@RestController
@RequestMapping("/api/v1/events")
public class EventStreamController {

    private static final Logger log = LoggerFactory.getLogger(EventStreamController.class);

    private record Subscription(SseEmitter emitter, long tenantId, Set<String> topics) {
    }

    private final Set<Subscription> subscriptions = new CopyOnWriteArraySet<>();
    /** 近期事件缓冲（供 Last-Event-ID 断线重放）。 */
    private final Deque<String> buffer = new ArrayDeque<>();
    private static final int BUFFER_MAX = 500;
    private final ObjectMapper objectMapper;

    public EventStreamController(RedisEventBus bus, ObjectMapper objectMapper,
                                 @Value("${maas.events.channel:maas:events}") String channel) {
        this.objectMapper = objectMapper;
        bus.subscribe(channel, this::onEvent);
    }

    /** 建立 SSE 连接；topics 逗号分隔（空=全部）。 */
    @GetMapping(value = "/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter stream(@RequestParam(required = false) String topics,
                             @RequestHeader(value = "X-Tenant-Id", required = false) String tenantHeader,
                             @RequestHeader(value = "Last-Event-ID", required = false) String lastEventId) {
        long tenant = TenantContext.getTenantId();
        if (tenant == 0 && tenantHeader != null && !tenantHeader.isBlank()) {
            try {
                tenant = Long.parseLong(tenantHeader.trim());
            } catch (NumberFormatException ignored) {
                tenant = 0;
            }
        }
        Set<String> topicSet = topics == null || topics.isBlank()
                ? Set.of()
                : Arrays.stream(topics.split(",")).map(String::trim).filter(s -> !s.isEmpty())
                        .collect(Collectors.toSet());
        SseEmitter emitter = new SseEmitter(0L);
        Subscription sub = new Subscription(emitter, tenant, topicSet);
        subscriptions.add(sub);
        Runnable remove = () -> subscriptions.remove(sub);
        emitter.onCompletion(remove);
        emitter.onTimeout(remove);
        emitter.onError(t -> remove.run());
        replay(sub, lastEventId);
        try {
            emitter.send(SseEmitter.event().comment("connected"));
        } catch (Exception ignored) {
            subscriptions.remove(sub);
        }
        return emitter;
    }

    /** 断线重放：按 Last-Event-ID 补发缓冲中匹配事件。 */
    private void replay(Subscription sub, String lastEventId) {
        synchronized (buffer) {
            boolean found = lastEventId == null || lastEventId.isBlank();
            int fallback = Math.max(0, buffer.size() - 50);
            int i = 0;
            for (String json : buffer) {
                boolean after = found || i >= fallback;
                i++;
                if (lastEventId != null && lastEventId.equals(idOf(json))) {
                    found = true;
                    continue;
                }
                if (after) {
                    send(sub, json);
                }
            }
        }
    }

    private String idOf(String json) {
        try {
            JsonNode root = objectMapper.readTree(json);
            return root.path("eventId").asText("");
        } catch (Exception ex) {
            return "";
        }
    }

    /** 分发 Redis 事件到匹配的 SSE 连接。 */
    private void onEvent(String json) {
        try {
            JsonNode root = objectMapper.readTree(json);
            String topic = root.path("topic").asText("");
            long tenant = root.path("tenantId").asLong();
            JsonNode data = root.path("data");
            String id = root.path("eventId").asText(data.path("id").asText(""));
            synchronized (buffer) {
                buffer.addLast(json);
                while (buffer.size() > BUFFER_MAX) {
                    buffer.removeFirst();
                }
            }
            for (Subscription sub : subscriptions) {
                if (sub.tenantId() != tenant) {
                    continue;
                }
                if (!sub.topics().isEmpty() && !sub.topics().contains(topic)) {
                    continue;
                }
                send(sub, json, id, topic, data);
            }
        } catch (Exception ex) {  // noqa: BLE001
            log.debug("[SSE] dispatch failed: {}", ex.getMessage());
        }
    }

    private void send(Subscription sub, String json) {
        try {
            JsonNode root = objectMapper.readTree(json);
            send(sub, json, root.path("eventId").asText(root.path("data").path("id").asText("")),
                    root.path("topic").asText(""), root.path("data"));
        } catch (Exception ex) {
            subscriptions.remove(sub);
        }
    }

    private void send(Subscription sub, String json, String id, String topic, JsonNode data) {
        if (!sub.topics().isEmpty() && !sub.topics().contains(topic)) {
            return;
        }
        try {
            sub.emitter().send(SseEmitter.event().id(id).name(topic).data(data));
        } catch (Exception ex) {
            subscriptions.remove(sub);
        }
    }

    /** 心跳保活（15s）。 */
    @Scheduled(fixedRate = 15000)
    public void heartbeat() {
        for (Subscription sub : subscriptions) {
            try {
                sub.emitter().send(SseEmitter.event().comment("ping"));
            } catch (Exception ex) {
                subscriptions.remove(sub);
            }
        }
    }
}
