/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.admin.domain.repository;

import com.maas.admin.domain.entity.AuditLog;
import com.maas.common.core.result.PageResult;

/**
 * 审计日志仓储端口。
 *
 * <p>分层：domain 定义接口，infrastructure 实现。</p>
 */
public interface AuditLogRepository {

    /** 保存审计日志。 */
    AuditLog save(AuditLog log);

    /** 分页查询。 */
    PageResult<AuditLog> page(long tenantId, String action, String resource, long page, long size);
}
