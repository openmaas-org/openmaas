/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.admin.infrastructure.persistence.converter;

import com.maas.admin.domain.entity.Tenant;
import com.maas.admin.infrastructure.persistence.po.TenantPO;

/**
 * 租户实体 ↔ PO 转换器。
 *
 * <p>分层：infrastructure。</p>
 */
public final class TenantConverter {

    private TenantConverter() {
    }

    /** PO → 领域实体。 */
    public static Tenant toDomain(TenantPO po) {
        if (po == null) {
            return null;
        }
        Tenant tenant = new Tenant();
        tenant.setId(po.getId());
        tenant.setCode(po.getCode());
        tenant.setDomain(po.getDomain());
        tenant.setName(po.getName());
        tenant.setDescription(po.getDescription());
        tenant.setStatus(po.getStatus());
        tenant.setQuotaJson(po.getQuotaJson());
        tenant.setDefaultRole(po.getDefaultRole());
        tenant.setCreatedBy(po.getCreatedBy());
        tenant.setUpdatedBy(po.getUpdatedBy());
        tenant.setCreatedAt(po.getCreatedAt());
        tenant.setUpdatedAt(po.getUpdatedAt());
        tenant.setVersion(po.getVersion());
        return tenant;
    }

    /** 领域实体 → PO。 */
    public static TenantPO toPo(Tenant tenant) {
        if (tenant == null) {
            return null;
        }
        TenantPO po = new TenantPO();
        po.setId(tenant.getId());
        po.setCode(tenant.getCode());
        po.setDomain(tenant.getDomain());
        po.setName(tenant.getName());
        po.setDescription(tenant.getDescription());
        po.setStatus(tenant.getStatus());
        po.setQuotaJson(tenant.getQuotaJson());
        po.setDefaultRole(tenant.getDefaultRole());
        po.setCreatedBy(tenant.getCreatedBy());
        po.setUpdatedBy(tenant.getUpdatedBy());
        po.setCreatedAt(tenant.getCreatedAt());
        po.setUpdatedAt(tenant.getUpdatedAt());
        po.setVersion(tenant.getVersion());
        return po;
    }
}
