/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.serving.domain.port;

import java.util.Map;

/**
 * 模型体验审计端口（写管理面审计日志）。
 *
 * <p>分层：domain。app 只依赖本端口，基础设施负责 HTTP 实现。</p>
 */
public interface ModelServiceAuditPort {

    /**
     * 使用当前请求用户写审计。
     *
     * @param action     动作
     * @param resource   资源类型
     * @param resourceId 资源 ID
     * @param detail     安全摘要
     */
    void record(String action, String resource, String resourceId, Map<String, Object> detail);

    /**
     * 使用显式用户写审计（异步任务场景）。
     *
     * @param tenantId   租户
     * @param userId     用户 ID
     * @param username   用户名
     * @param action     动作
     * @param resource   资源类型
     * @param resourceId 资源 ID
     * @param detail     安全摘要
     */
    void recordForUser(Long tenantId, String userId, String username, String action,
                       String resource, String resourceId, Map<String, Object> detail);
}
