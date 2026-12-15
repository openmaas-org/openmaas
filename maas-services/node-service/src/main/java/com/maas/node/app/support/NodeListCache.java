/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.node.app.support;

import com.maas.node.domain.entity.Node;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * 节点列表内存缓存：短 TTL + 版本失效，降低首屏重复查询。
 *
 * <p>注册/心跳/状态变更/重命名/移除等操作调用 {@link #bump()} 失效。</p>
 */
@Component
public class NodeListCache {

    private final AtomicLong version = new AtomicLong();
    private final long ttlMs;
    private volatile Snapshot snapshot;

    public NodeListCache(@Value("${maas.node.list-cache-ttl-ms:3000}") long ttlMs) {
        this.ttlMs = Math.max(0, ttlMs);
    }

    private record Snapshot(long version, long at, List<Node> all) {
    }

    /** 命中返回列表，否则 null。 */
    public List<Node> get() {
        Snapshot s = snapshot;
        if (s == null || s.version() != version.get() || System.currentTimeMillis() - s.at() > ttlMs) {
            return null;
        }
        return s.all();
    }

    /** 写入快照。 */
    public void put(List<Node> all) {
        snapshot = new Snapshot(version.get(), System.currentTimeMillis(), all);
    }

    /** 失效（数据变更时调用）。 */
    public void bump() {
        version.incrementAndGet();
    }
}
