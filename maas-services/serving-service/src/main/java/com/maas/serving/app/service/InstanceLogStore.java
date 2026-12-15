/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.serving.app.service;

import org.springframework.stereotype.Component;

import java.time.OffsetDateTime;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 推理实例运行日志环形缓冲（M0 内存版）。
 *
 * <p>分层：app。key=instanceId(=taskId)，最多保留每实例 {@link #MAX_LINES} 行。</p>
 */
@Component
public class InstanceLogStore {

    /** 每实例最大保留行数。 */
    private static final int MAX_LINES = 200;

    private final Map<String, Deque<LogLine>> buffers = new ConcurrentHashMap<>();

    /**
     * 追加一行日志。
     *
     * @param instanceId 实例 ID
     * @param level      级别
     * @param message    内容
     */
    public void append(String instanceId, String level, String message) {
        if (instanceId == null) {
            return;
        }
        Deque<LogLine> deque = buffers.computeIfAbsent(instanceId,
                key -> new ArrayDeque<>());
        synchronized (deque) {
            deque.addLast(new LogLine(OffsetDateTime.now(), level, message));
            while (deque.size() > MAX_LINES) {
                deque.removeFirst();
            }
        }
    }

    /**
     * 读取某实例日志（时间正序）。
     *
     * @param instanceId 实例 ID
     * @return 日志行列表（无则空列表）
     */
    public List<LogLine> list(String instanceId) {
        Deque<LogLine> deque = buffers.get(instanceId);
        if (deque == null) {
            return List.of();
        }
        synchronized (deque) {
            return new ArrayList<>(deque);
        }
    }

    /** 清空某实例日志。 */
    public void clear(String instanceId) {
        buffers.remove(instanceId);
    }

    /**
     * 日志行。
     *
     * @param time    时间
     * @param level   级别
     * @param message 内容
     */
    public record LogLine(OffsetDateTime time, String level, String message) {
    }
}
