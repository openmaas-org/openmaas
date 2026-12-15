/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.chat.adapter.web.sse;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.maas.chat.app.port.ChatEvent;
import com.maas.chat.app.port.ChatEventPublisher;
import com.maas.chat.app.service.ChatPresenceService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;

/** 单实例 SSE 事件中心（M0.0）。 */
@Component
public class ChatEventHub implements ChatEventPublisher {

    private static final Logger log = LoggerFactory.getLogger(ChatEventHub.class);

    private final ObjectMapper objectMapper;
    private final ChatPresenceService presence;
    private final Map<Long, Channel> channels = new ConcurrentHashMap<>();
    private final Map<SseEmitter, Long> emitterUsers = new ConcurrentHashMap<>();
    private final Map<Long, Set<SseEmitter>> userEmitters = new ConcurrentHashMap<>();

    public ChatEventHub(ObjectMapper objectMapper, ChatPresenceService presence) {
        this.objectMapper = objectMapper;
        this.presence = presence;
    }

    /**
     * 订阅会话事件；先补发 durable backlog，再加入 live。
     *
     * @param conversationId 会话 ID
     * @param afterSeq       断点序号（可空，空则不回放）
     * @param emitter        SSE emitter
     * @param loader         backlog 加载器
     * @param userId         当前用户 ID
     */
    public void subscribe(long conversationId, Long afterSeq, SseEmitter emitter,
                          Function<Long, List<ChatEvent>> loader, long userId) {
        Channel channel = channel(conversationId);
        synchronized (channel.lock) {
            try {
                if (afterSeq != null && afterSeq >= 0) {
                    for (ChatEvent event : loader.apply(afterSeq)) {
                        send(channel, emitter, event);
                    }
                }
                channel.emitters.add(emitter);
                emitterUsers.put(emitter, userId);
                userEmitters.computeIfAbsent(userId, key -> java.util.concurrent.ConcurrentHashMap.newKeySet())
                        .add(emitter);
                presence.online(userId);
                emitter.onCompletion(() -> remove(conversationId, emitter));
                emitter.onTimeout(() -> remove(conversationId, emitter));
                emitter.onError(ex -> remove(conversationId, emitter));
            } catch (Exception ex) {
                log.warn("[CHAT SSE] replay failed conversation={}: {}", conversationId, ex.getMessage());
                emitter.completeWithError(ex);
            }
        }
    }

    @Override
    public void publish(ChatEvent event) {
        Channel channel = channel(event.conversationId());
        synchronized (channel.lock) {
            List<SseEmitter> dead = new ArrayList<>();
            for (SseEmitter emitter : channel.emitters) {
                if (!send(channel, emitter, event)) {
                    dead.add(emitter);
                }
            }
            channel.emitters.removeAll(dead);
        }
    }

    /** 心跳：SSE 注释，不占事件序号。 */
    @Scheduled(fixedRate = 15000)
    public void heartbeat() {
        for (Map.Entry<Long, Channel> entry : channels.entrySet()) {
            Channel channel = entry.getValue();
            synchronized (channel.lock) {
                List<SseEmitter> dead = new ArrayList<>();
                for (SseEmitter emitter : channel.emitters) {
                    try {
                        emitter.send(SseEmitter.event().comment("ping"));
                    } catch (Exception ex) {
                        dead.add(emitter);
                    }
                }
                channel.emitters.removeAll(dead);
            }
        }
    }

    private boolean send(Channel channel, SseEmitter emitter, ChatEvent event) {
        try {
            ChatEventEnvelope envelope = new ChatEventEnvelope(
                    1, event.eventId(), event.seq() == null ? null : event.seq().intValue(), event.type(), event.conversationId(),
                    event.turnId(), event.messageId(), null, null, event.stage(), event.at(), event.data());
            SseEmitter.SseEventBuilder builder = SseEmitter.event()
                    .name(event.type())
                    .data(objectMapper.writeValueAsString(envelope), MediaType.APPLICATION_JSON);
            if (event.seq() != null) {
                builder.id(String.valueOf(event.seq()));
            }
            emitter.send(builder);
            return true;
        } catch (IOException | IllegalStateException ex) {
            return false;
        }
    }

    private void remove(long conversationId, SseEmitter emitter) {
        Channel channel = channels.get(conversationId);
        if (channel != null) {
            synchronized (channel.lock) {
                channel.emitters.remove(emitter);
            }
        }
        Long userId = emitterUsers.remove(emitter);
        if (userId != null) {
            Set<SseEmitter> set = userEmitters.get(userId);
            if (set != null) {
                set.remove(emitter);
                if (set.isEmpty()) {
                    userEmitters.remove(userId);
                    presence.offline(userId);
                }
            }
        }
    }

    private Channel channel(long conversationId) {
        return channels.computeIfAbsent(conversationId, id -> new Channel());
    }

    private static final class Channel {
        private final Object lock = new Object();
        private final List<SseEmitter> emitters = new ArrayList<>();
    }
}
