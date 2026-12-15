/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.admin.infrastructure.persistence.converter;

import com.maas.admin.domain.entity.AuditLog;
import com.maas.admin.infrastructure.persistence.po.AuditLogPO;

/**
 * 审计日志实体 → PO 转换器。
 *
 * <p>分层：infrastructure。</p>
 */
public final class AuditLogConverter {

    private AuditLogConverter() {
    }

    /** PO → 领域实体。 */
    public static AuditLog toDomain(AuditLogPO po) {
        if (po == null) {
            return null;
        }
        AuditLog log = new AuditLog();
        log.setId(po.getId());
        log.setTenantId(po.getTenantId());
        log.setUserId(po.getUserId());
        log.setUsername(po.getUsername());
        log.setAction(po.getAction());
        log.setResource(po.getResource());
        log.setResourceId(po.getResourceId());
        log.setDetailJson(po.getDetailJson());
        log.setIp(po.getIp());
        log.setUserAgent(po.getUserAgent());
        log.setCreatedAt(po.getCreatedAt());
        return log;
    }

    /** 领域实体 → PO。 */
    public static AuditLogPO toPo(AuditLog log) {
        if (log == null) {
            return null;
        }
        AuditLogPO po = new AuditLogPO();
        po.setId(log.getId());
        po.setTenantId(log.getTenantId());
        po.setUserId(log.getUserId());
        po.setUsername(log.getUsername());
        po.setAction(log.getAction());
        po.setResource(log.getResource());
        po.setResourceId(log.getResourceId());
        po.setDetailJson(log.getDetailJson());
        po.setIp(log.getIp());
        po.setUserAgent(log.getUserAgent());
        po.setCreatedAt(log.getCreatedAt());
        return po;
    }
}
