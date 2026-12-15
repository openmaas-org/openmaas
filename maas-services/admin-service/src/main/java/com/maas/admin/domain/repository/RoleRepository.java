/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.admin.domain.repository;

import com.maas.admin.domain.entity.Role;

import java.util.List;
import java.util.Optional;

/**
 * 角色仓储端口。
 *
 * <p>分层：domain 定义接口，infrastructure 实现。</p>
 */
public interface RoleRepository {

    /** 列出内置(tenant=0) + 指定租户自定义角色。 */
    List<Role> listForTenant(long tenantId);

    /** 按角色码查询（含内置）。 */
    Optional<Role> findByCode(long tenantId, String code);

    /** 按 ID 查询。 */
    Optional<Role> findById(Long id);

    /** 同租户角色码是否存在。 */
    boolean existsByCode(long tenantId, String code);

    /** 新增并回填 ID。 */
    Role save(Role role);

    /** 更新。 */
    void update(Role role);

    /** 逻辑删除。 */
    void softDelete(Long id);
}
