/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.common.core.audit;

/**
 * 审计用户上下文（ThreadLocal）。
 *
 * <p>分层：common-core。由 adapter 层（如 common-web 的 {@code UserContextFilter}）在请求入口写入，
 * 供 common-mybatis 的审计填充器填充 {@code createdBy/updatedBy}；请求结束必须 {@link #clear()}。</p>
 */
public final class AuditUser {

    private static final ThreadLocal<String> USER_ID = new ThreadLocal<>();
    private static final ThreadLocal<String> USERNAME = new ThreadLocal<>();

    private AuditUser() {
    }

    /** 设置当前审计用户。 */
    public static void set(String userId, String username) {
        USER_ID.set(userId);
        USERNAME.set(username);
    }

    /** 当前用户主体（优先用户 ID，其次用户名）。 */
    public static String current() {
        String id = USER_ID.get();
        if (id != null && !id.isBlank()) {
            return id;
        }
        String name = USERNAME.get();
        return name != null && !name.isBlank() ? name : null;
    }

    /** 清除。 */
    public static void clear() {
        USER_ID.remove();
        USERNAME.remove();
    }
}
