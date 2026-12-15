/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.common.core.trace;

import java.util.UUID;

/**
 * 链路追踪 ID 上下文。
 *
 * <p>分层：common-core。adapter 层从请求头读取（无则生成），业务日志与统一响应体携带。</p>
 */
public final class TraceIdHolder {

    /** 链路追踪请求头；跨服务调用需透传。 */
    public static final String TRACE_HEADER = "X-Trace-Id";

    private static final ThreadLocal<String> CURRENT = new ThreadLocal<>();

    private TraceIdHolder() {
    }

    /**
     * 设置当前线程 traceId。
     *
     * @param traceId 追踪 ID，为空时清除
     */
    public static void set(String traceId) {
        if (traceId == null || traceId.isBlank()) {
            CURRENT.remove();
        } else {
            CURRENT.set(traceId);
        }
    }

    /**
     * 获取当前线程 traceId；未设置时返回 null。
     *
     * @return traceId 或 null
     */
    public static String get() {
        return CURRENT.get();
    }

    /**
     * 获取当前 traceId，不存在则生成一个并写入上下文。
     *
     * @return 非空 traceId
     */
    public static String getOrCreate() {
        String existing = CURRENT.get();
        if (existing != null) {
            return existing;
        }
        String generated = UUID.randomUUID().toString().replace("-", "");
        CURRENT.set(generated);
        return generated;
    }

    /** 清除当前线程 traceId。 */
    public static void clear() {
        CURRENT.remove();
    }
}
