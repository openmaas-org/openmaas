/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.admin.app.service;

import com.maas.admin.app.support.PermissionCatalog;
import com.maas.admin.domain.entity.Role;
import com.maas.admin.domain.repository.RoleRepository;
import com.maas.admin.domain.vo.RoleCodes;
import com.maas.common.core.error.ErrorCode;
import com.maas.common.core.exception.BizException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 角色服务：内置/自定义角色查询与生命周期。
 *
 * <p>分层：app。系统内置角色不可删除/改名；自定义角色按租户管理。</p>
 */
@Service
public class RoleService {

    /** 权限拦截开关的 system_setting 键。 */
    public static final String PERMISSION_ENABLED_KEY = "security.permission_enabled";

    private final RoleRepository repository;
    private final AuditService auditService;
    private final SystemSettingService settingService;

    public RoleService(RoleRepository repository, AuditService auditService,
                       SystemSettingService settingService) {
        this.repository = repository;
        this.auditService = auditService;
        this.settingService = settingService;
    }

    /** 列出内置 + 租户自定义角色。 */
    public List<Role> list(long tenantId) {
        return repository.listForTenant(tenantId);
    }

    /**
     * 生效权限（供网关注入）：开关 + 角色权限 JSON。
     *
     * @param tenantId 租户（自定义角色用）
     * @param role     角色码
     * @return {enabled, permissions}
     */
    public Map<String, Object> effectivePermissions(long tenantId, String role) {
        boolean enabled = "true".equalsIgnoreCase(
                settingService.resolve(0L, PERMISSION_ENABLED_KEY));
        Role resolved = repository.findByCode(tenantId, role)
                .orElseGet(() -> repository.findByCode(0L, role).orElse(null));
        String permissions = resolved == null || resolved.getPermissions() == null
                ? "{}" : resolved.getPermissions();
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("enabled", enabled);
        result.put("permissions", permissions);
        return result;
    }

    /** 权限目录。 */
    public Map<String, List<String>> catalog() {
        return PermissionCatalog.modules();
    }

    /**
     * 创建租户自定义角色。
     *
     * @param tenantId    租户
     * @param code        角色码
     * @param name        显示名
     * @param description 描述
     * @param permissions 权限 JSON
     * @return 新建角色
     */
    @Transactional
    public Role create(long tenantId, String code, String name, String description,
                       String permissions) {
        if (tenantId == 0L) {
            throw new BizException(ErrorCode.INVALID_PARAM, "内置角色由系统维护，请指定租户");
        }
        if (code == null || code.isBlank()) {
            throw new BizException(ErrorCode.INVALID_PARAM, "角色码不能为空");
        }
        if (repository.existsByCode(tenantId, code)) {
            throw new BizException(ErrorCode.INVALID_PARAM, "角色码已存在");
        }
        Role role = new Role();
        role.setTenantId(tenantId);
        role.setCode(code.trim().toUpperCase());
        role.setName(name == null || name.isBlank() ? code : name);
        role.setDescription(description);
        role.setIsSystem(false);
        role.setPermissions(permissions == null || permissions.isBlank() ? "{}" : permissions);
        repository.save(role);
        auditService.record(tenantId, "create", "role", String.valueOf(role.getId()), null);
        return role;
    }

    /**
     * 更新角色（display_name/description/permissions）。
     *
     * @param id          角色 ID
     * @param name        显示名，可空
     * @param description 描述，可空
     * @param permissions 权限 JSON，可空
     * @return 更新后角色
     */
    @Transactional
    public Role update(Long id, String name, String description, String permissions) {
        Role role = require(id);
        if (name != null && !name.isBlank()) {
            role.setName(name);
        }
        if (description != null) {
            role.setDescription(description);
        }
        if (permissions != null && !permissions.isBlank()) {
            role.setPermissions(permissions);
        }
        repository.update(role);
        auditService.record(role.getTenantId(), "update", "role", String.valueOf(id), null);
        return role;
    }

    /**
     * 角色详情。
     *
     * @param id 角色 ID
     * @return 角色
     */
    public Role detail(Long id) {
        return require(id);
    }

    /**
     * 删除角色（系统内置不可删）。
     *
     * @param id 角色 ID
     */
    @Transactional
    public void delete(Long id) {
        Role role = require(id);
        if (Boolean.TRUE.equals(role.getIsSystem()) || RoleCodes.ALL.contains(role.getCode())) {
            throw new BizException(ErrorCode.INVALID_PARAM, "系统内置角色不可删除");
        }
        repository.softDelete(id);
        auditService.record(role.getTenantId(), "delete", "role", String.valueOf(id), null);
    }

    private Role require(Long id) {
        return repository.findById(id)
                .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "角色不存在"));
    }
}
