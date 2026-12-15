/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.common.redis.event;

import org.springframework.data.redis.connection.Message;
import org.springframework.data.redis.connection.MessageListener;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.listener.ChannelTopic;
import org.springframework.data.redis.listener.RedisMessageListenerContainer;

import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

/**
 * Redis Pub/Sub 事件总线（跨实例广播）。
 *
 * <p>分层：common-redis。发布/订阅 JSON 字符串消息；用于 SSE 实时推送的多副本广播。</p>
 */
public class RedisEventBus {

    private final StringRedisTemplate template;
    private final RedisMessageListenerContainer container;
    private final Map<String, MessageListener> listeners = new ConcurrentHashMap<>();

    public RedisEventBus(StringRedisTemplate template, RedisMessageListenerContainer container) {
        this.template = template;
        this.container = container;
    }

    /** 发布到频道。 */
    public void publish(String channel, String payload) {
        template.convertAndSend(channel, payload);
    }

    /** 订阅频道（每频道仅保留一个监听；重复调用覆盖）。 */
    public void subscribe(String channel, Consumer<String> handler) {
        MessageListener listener = (Message message, byte[] pattern) ->
                handler.accept(new String(message.getBody(), StandardCharsets.UTF_8));
        MessageListener old = listeners.put(channel, listener);
        if (old != null) {
            container.removeMessageListener(old);
        }
        container.addMessageListener(listener, new ChannelTopic(channel));
    }
}
