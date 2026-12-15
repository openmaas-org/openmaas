/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.admin.infrastructure.persistence.converter;

import com.maas.admin.domain.entity.AdminUser;
import com.maas.admin.infrastructure.persistence.po.AdminUserPO;

/**
 * 用户实体 ↔ PO 转换器。
 *
 * <p>分层：infrastructure。</p>
 */
public final class AdminUserConverter {

    private AdminUserConverter() {
    }

    /** PO → 领域实体。 */
    public static AdminUser toDomain(AdminUserPO po) {
        if (po == null) {
            return null;
        }
        AdminUser user = new AdminUser();
        user.setId(po.getId());
        user.setTenantId(po.getTenantId());
        user.setUsername(po.getUsername());
        user.setDisplayName(po.getDisplayName());
        user.setEmail(po.getEmail());
        user.setDescription(po.getDescription());
        user.setPasswordHash(po.getPasswordHash());
        user.setStatus(po.getStatus());
        user.setIsPlatformAdmin(po.getIsPlatformAdmin());
        user.setMustChangePassword(po.getMustChangePassword());
        user.setLastLoginAt(po.getLastLoginAt());
        user.setCreatedBy(po.getCreatedBy());
        user.setUpdatedBy(po.getUpdatedBy());
        user.setCreatedAt(po.getCreatedAt());
        user.setUpdatedAt(po.getUpdatedAt());
        user.setVersion(po.getVersion());
        return user;
    }

    /** 领域实体 → PO。 */
    public static AdminUserPO toPo(AdminUser user) {
        if (user == null) {
            return null;
        }
        AdminUserPO po = new AdminUserPO();
        po.setId(user.getId());
        po.setTenantId(user.getTenantId());
        po.setUsername(user.getUsername());
        po.setDisplayName(user.getDisplayName());
        po.setEmail(user.getEmail());
        po.setDescription(user.getDescription());
        po.setPasswordHash(user.getPasswordHash());
        po.setStatus(user.getStatus());
        po.setIsPlatformAdmin(user.getIsPlatformAdmin());
        po.setMustChangePassword(user.getMustChangePassword());
        po.setLastLoginAt(user.getLastLoginAt());
        po.setCreatedBy(user.getCreatedBy());
        po.setUpdatedBy(user.getUpdatedBy());
        po.setCreatedAt(user.getCreatedAt());
        po.setUpdatedAt(user.getUpdatedAt());
        po.setVersion(user.getVersion());
        return po;
    }
}
