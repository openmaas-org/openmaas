/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.scheduler.app.support;

import java.util.concurrent.atomic.AtomicLong;

/**
 * 简易雪花 ID 生成（毫秒时间戳 << 20 + 自增序列）。
 *
 * <p>分层：app/support。M2 起统一复用，避免各服务重复实现。</p>
 */
public final class Ids {

    private static final AtomicLong SEQ = new AtomicLong(0);

    private Ids() {
    }

    /** 生成 ID。 */
    public static long next() {
        return (System.currentTimeMillis() << 20) | (SEQ.incrementAndGet() & 0xFFFFF);
    }
}
