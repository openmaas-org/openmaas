/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.admin.app.service;

import com.maas.admin.domain.entity.AuditLog;
import com.maas.admin.domain.repository.AuditLogRepository;
import com.maas.common.web.security.UserContext;
import org.springframework.stereotype.Service;

/**
 * 审计服务：记录管理操作。
 *
 * <p>分层：app。操作者取自 {@link UserContext}（网关注入）。</p>
 */
@Service
public class AuditService {

    private final AuditLogRepository repository;

    public AuditService(AuditLogRepository repository) {
        this.repository = repository;
    }

    /**
     * 记录一条审计。
     *
     * @param tenantId   租户 ID
     * @param action     动作
     * @param resource   资源类型
     * @param resourceId 资源 ID
     * @param detailJson 详情 JSON，可空
     */
    public void record(Long tenantId, String action, String resource, String resourceId,
                       String detailJson) {
        UserContext context = UserContext.get();
        AuditLog log = new AuditLog();
        log.setTenantId(tenantId);
        log.setUserId(context == null ? null : context.getUserId());
        log.setUsername(context == null ? null : context.getUsername());
        log.setAction(action);
        log.setResource(resource);
        log.setResourceId(resourceId);
        log.setDetailJson(detailJson);
        repository.save(log);
    }

    /**
     * 以显式用户信息记录审计（用于跨服务内部调用）。
     *
     * @param tenantId   租户 ID
     * @param userId     操作者 ID
     * @param username   操作者用户名
     * @param action     动作
     * @param resource   资源类型
     * @param resourceId 资源 ID
     * @param detailJson 详情 JSON
     */
    public void recordUser(Long tenantId, String userId, String username, String action,
                           String resource, String resourceId, String detailJson) {
        AuditLog log = new AuditLog();
        log.setTenantId(tenantId);
        log.setUserId(userId);
        log.setUsername(username);
        log.setAction(action);
        log.setResource(resource);
        log.setResourceId(resourceId);
        log.setDetailJson(detailJson);
        repository.save(log);
    }

    /**
     * 以显式操作者记录审计（用于登录等尚无 UserContext 的场景）。
     *
     * @param tenantId   租户 ID
     * @param username   操作者用户名
     * @param action     动作
     * @param resource   资源类型
     * @param resourceId 资源 ID
     * @param detailJson 详情 JSON，可空
     */
    public void recordActor(Long tenantId, String username, String action, String resource,
                            String resourceId, String detailJson) {
        AuditLog log = new AuditLog();
        log.setTenantId(tenantId);
        log.setUserId(null);
        log.setUsername(username);
        log.setAction(action);
        log.setResource(resource);
        log.setResourceId(resourceId);
        log.setDetailJson(detailJson);
        repository.save(log);
    }
}
