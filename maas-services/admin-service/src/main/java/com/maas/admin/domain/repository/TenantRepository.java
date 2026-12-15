/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.admin.domain.repository;

import com.maas.admin.domain.entity.Tenant;
import com.maas.common.core.result.PageResult;

import java.util.Optional;

/**
 * 租户仓储端口。
 *
 * <p>分层：domain 定义接口，infrastructure 实现。</p>
 */
public interface TenantRepository {

    /** 按 ID 查询。 */
    Optional<Tenant> findById(Long id);

    /** 按编码查询。 */
    Optional<Tenant> findByCode(String code);

    /** 按登录域名查询。 */
    Optional<Tenant> findByDomain(String domain);

    /** 新增并回填 ID。 */
    Tenant save(Tenant tenant);

    /** 更新。 */
    void update(Tenant tenant);

    /** 分页。 */
    PageResult<Tenant> page(String keyword, String status, long page, long size);

    /** 逻辑删除。 */
    void softDelete(Long id);
}
