/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.admin.infrastructure.persistence.converter;

import com.maas.admin.domain.entity.Role;
import com.maas.admin.infrastructure.persistence.po.RolePO;

/**
 * 角色实体 ↔ PO 转换器。
 *
 * <p>分层：infrastructure。</p>
 */
public final class RoleConverter {

    private RoleConverter() {
    }

    /** PO → 领域实体。 */
    public static Role toDomain(RolePO po) {
        if (po == null) {
            return null;
        }
        Role role = new Role();
        role.setId(po.getId());
        role.setTenantId(po.getTenantId());
        role.setCode(po.getCode());
        role.setName(po.getName());
        role.setDescription(po.getDescription());
        role.setIsSystem(po.getIsSystem());
        role.setPermissions(po.getPermissions());
        role.setCreatedBy(po.getCreatedBy());
        role.setUpdatedBy(po.getUpdatedBy());
        role.setCreatedAt(po.getCreatedAt());
        role.setUpdatedAt(po.getUpdatedAt());
        role.setVersion(po.getVersion());
        return role;
    }

    /** 领域实体 → PO。 */
    public static RolePO toPo(Role role) {
        if (role == null) {
            return null;
        }
        RolePO po = new RolePO();
        po.setId(role.getId());
        po.setTenantId(role.getTenantId());
        po.setCode(role.getCode());
        po.setName(role.getName());
        po.setDescription(role.getDescription());
        po.setIsSystem(role.getIsSystem());
        po.setPermissions(role.getPermissions());
        po.setCreatedBy(role.getCreatedBy());
        po.setUpdatedBy(role.getUpdatedBy());
        po.setCreatedAt(role.getCreatedAt());
        po.setUpdatedAt(role.getUpdatedAt());
        po.setVersion(role.getVersion());
        return po;
    }
}
