/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.admin.app.service;

import com.maas.admin.domain.entity.AuditLog;
import com.maas.admin.domain.repository.AuditLogRepository;
import com.maas.common.core.result.PageResult;
import org.springframework.stereotype.Service;

/**
 * 审计查询服务。
 *
 * <p>分层：app。</p>
 */
@Service
public class AuditQueryService {

    private final AuditLogRepository repository;

    public AuditQueryService(AuditLogRepository repository) {
        this.repository = repository;
    }

    /**
     * 分页查询。
     *
     * @param tenantId 租户
     * @param action   动作，可空
     * @param resource 资源，可空
     * @param page     页码
     * @param size     每页
     * @return 分页结果
     */
    public PageResult<AuditLog> page(long tenantId, String action, String resource,
                                     long page, long size) {
        return repository.page(tenantId, action, resource, page, size);
    }
}
