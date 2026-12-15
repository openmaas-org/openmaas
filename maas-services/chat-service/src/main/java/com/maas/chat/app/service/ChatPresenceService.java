/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.chat.app.service;

import org.springframework.stereotype.Service;

import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/** 单实例在线状态（按 SSE 连接计数）。 */
@Service
public class ChatPresenceService {

    private final ConcurrentHashMap<Long, AtomicInteger> online = new ConcurrentHashMap<>();

    /** 用户建立 SSE 连接。 */
    public void online(long userId) {
        online.computeIfAbsent(userId, key -> new AtomicInteger()).incrementAndGet();
    }

    /** 用户 SSE 连接关闭。 */
    public void offline(long userId) {
        online.computeIfPresent(userId, (key, count) -> count.decrementAndGet() <= 0 ? null : count);
    }

    /** 是否在线。 */
    public boolean isOnline(long userId) {
        AtomicInteger count = online.get(userId);
        return count != null && count.get() > 0;
    }
}
