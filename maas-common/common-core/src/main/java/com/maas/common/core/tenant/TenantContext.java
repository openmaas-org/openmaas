/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.common.core.tenant;

/**
 * 租户上下文。
 *
 * <p>分层：common-core。adapter 层从请求头解析租户并写入，domain 层不感知租户，
 * infrastructure 层的 MyBatis 拦截器据此自动注入 {@code tenant_id}。</p>
 * <p>M0 使用 ThreadLocal；M1 接入异步任务时切换为 TransmittableThreadLocal 以保证跨线程传递。</p>
 */
public final class TenantContext {

    /** 租户请求头；跨服务 Feign 调用需透传。 */
    public static final String TENANT_HEADER = "X-Tenant-Id";

    /** 私有化单租户默认租户 ID。 */
    public static final long DEFAULT_TENANT_ID = 0L;

    private static final ThreadLocal<Long> CURRENT = new ThreadLocal<>();

    private TenantContext() {
    }

    /**
     * 设置当前线程租户 ID。
     *
     * @param tenantId 租户 ID，null 时清除
     */
    public static void set(Long tenantId) {
        if (tenantId == null) {
            CURRENT.remove();
        } else {
            CURRENT.set(tenantId);
        }
    }

    /**
     * 获取当前线程租户 ID，未设置时返回默认租户。
     *
     * @return 租户 ID
     */
    public static long getTenantId() {
        Long value = CURRENT.get();
        return value == null ? DEFAULT_TENANT_ID : value;
    }

    /** 清除当前线程租户，避免线程池串租户。 */
    public static void clear() {
        CURRENT.remove();
    }
}
