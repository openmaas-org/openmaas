/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.common.web.security;

/**
 * 当前请求用户上下文（由网关注入的请求头解析）。
 *
 * <p>分层：common-web。仅在 adapter 层使用；domain 不感知。</p>
 */
public final class UserContext {

    /** 角色：平台管理员（跨租户）。 */
    public static final String ROLE_PLATFORM_ADMIN = "PLATFORM_ADMIN";

    private static final ThreadLocal<UserContext> CURRENT = new ThreadLocal<>();

    private final String userId;
    private final String username;
    private final String role;
    private final Long tenantId;

    public UserContext(String userId, String username, String role, Long tenantId) {
        this.userId = userId;
        this.username = username;
        this.role = role;
        this.tenantId = tenantId;
    }

    /** 设置当前用户。 */
    public static void set(UserContext context) {
        CURRENT.set(context);
    }

    /** 获取当前用户，可能为空。 */
    public static UserContext get() {
        return CURRENT.get();
    }

    /** 清除，避免线程池串用户。 */
    public static void clear() {
        CURRENT.remove();
    }

    /** 是否平台管理员。 */
    public static boolean isPlatformAdmin() {
        UserContext ctx = CURRENT.get();
        return ctx != null && ROLE_PLATFORM_ADMIN.equals(ctx.role);
    }

    public String getUserId() {
        return userId;
    }

    public String getUsername() {
        return username;
    }

    public String getRole() {
        return role;
    }

    public Long getTenantId() {
        return tenantId;
    }
}
