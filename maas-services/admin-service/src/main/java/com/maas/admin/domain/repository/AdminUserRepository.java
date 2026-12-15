/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.admin.domain.repository;

import com.maas.admin.domain.entity.AdminUser;
import com.maas.common.core.result.PageResult;

import java.util.List;
import java.util.Optional;

/**
 * 用户仓储端口。
 *
 * <p>分层：domain 定义接口，infrastructure 用 MyBatis-Plus/JdbcTemplate 实现。</p>
 */
public interface AdminUserRepository {

    /** 按租户+登录名查询。 */
    Optional<AdminUser> findByUsername(long tenantId, String username);

    /** 按 ID 查询。 */
    Optional<AdminUser> findById(Long id);

    /** 新增并回填 ID。 */
    AdminUser save(AdminUser user);

    /** 更新。 */
    void update(AdminUser user);

    /** 分页。 */
    PageResult<AdminUser> page(Long tenantId, String keyword, long page, long size);

    /** 覆盖用户角色。 */
    /**
     * 覆盖用户角色（租户感知：优先本租户自定义角色，其次系统内置 tenant_id=0）。
     *
     * @param userId    用户 ID
     * @param tenantId  用户所属租户
     * @param roleCodes 角色码
     * @return 未识别的角色码（供上层报错）
     */
    List<String> replaceRoles(Long userId, long tenantId, List<String> roleCodes);

    /** 查询用户角色码。 */
    List<String> roleCodes(Long userId);

    /** 逻辑删除。 */
    void softDelete(Long id);

    /** 启用状态的平台管理员数量（保护最后一个平台管理员）。 */
    long countActivePlatformAdmins();
}
