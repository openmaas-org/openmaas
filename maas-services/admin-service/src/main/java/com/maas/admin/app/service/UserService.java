/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.admin.app.service;

import com.maas.admin.app.dto.UserCreateCmd;
import com.maas.admin.app.dto.UserUpdateCmd;
import com.maas.admin.app.dto.VerifyResult;
import com.maas.admin.app.support.GatewaySessionRevoker;
import com.maas.admin.app.support.PasswordHasher;
import com.maas.admin.domain.entity.AdminUser;
import com.maas.admin.domain.entity.Tenant;
import com.maas.admin.domain.repository.AdminUserRepository;
import com.maas.admin.domain.repository.TenantRepository;
import com.maas.admin.domain.vo.RoleCodes;
import com.maas.common.core.error.ErrorCode;
import com.maas.common.core.exception.BizException;
import com.maas.common.core.result.PageResult;
import com.maas.common.web.security.UserContext;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashSet;
import java.util.List;
import java.util.Objects;

/**
 * 用户服务：CRUD、角色分配、登录校验。
 *
 * <p>分层：app。租户管理员只能操作本租户；平台管理员跨租户。</p>
 */
@Service
public class UserService {

    private final AdminUserRepository repository;
    private final TenantRepository tenantRepository;
    private final PasswordHasher passwordHasher;
    private final AuditService auditService;
    private final GatewaySessionRevoker sessionRevoker;

    public UserService(AdminUserRepository repository, TenantRepository tenantRepository,
                       PasswordHasher passwordHasher, AuditService auditService,
                       GatewaySessionRevoker sessionRevoker) {
        this.repository = repository;
        this.tenantRepository = tenantRepository;
        this.passwordHasher = passwordHasher;
        this.auditService = auditService;
        this.sessionRevoker = sessionRevoker;
    }

    /** 分页查询（按当前操作者可见租户）。 */
    public PageResult<AdminUser> page(Long tenantId, String keyword, long page, long size) {
        Long scope = resolveScope(tenantId);
        PageResult<AdminUser> result = repository.page(scope, keyword, page, size);
        result.records().forEach(u -> u.setRoles(repository.roleCodes(u.getId())));
        return result;
    }

    /** 列表可见范围：平台管理员可跨租户（null=全部）；否则限本租户。 */
    private Long resolveScope(Long requested) {
        if (UserContext.isPlatformAdmin() || UserContext.get() == null) {
            return requested;
        }
        Long own = UserContext.get().getTenantId();
        return own == null ? 0L : own;
    }

    /** 创建用户。 */
    @Transactional
    public AdminUser create(UserCreateCmd cmd) {
        long tenantId = resolveTenant(cmd.tenantId());
        if (repository.findByUsername(tenantId, cmd.username()).isPresent()) {
            throw new BizException(ErrorCode.INVALID_PARAM, "登录名已存在");
        }
        AdminUser user = new AdminUser();
        user.setTenantId(tenantId);
        user.setUsername(cmd.username().trim());
        user.setDisplayName(cmd.displayName());
        user.setEmail(cmd.email());
        user.setDescription(cmd.description());
        user.setPasswordHash(passwordHasher.hash(cmd.password()));
        user.setStatus(AdminUser.STATUS_ACTIVE);
        user.setIsPlatformAdmin(Boolean.TRUE.equals(cmd.platformAdmin()));
        user.setMustChangePassword(true);
        repository.save(user);
        List<String> codes = normalizeRoles(cmd.roles(), user.getIsPlatformAdmin(), tenantId);
        rejectUnresolved(tenantId, repository.replaceRoles(user.getId(), tenantId, codes));
        user.setRoles(repository.roleCodes(user.getId()));
        auditService.record(tenantId, "create", "user", String.valueOf(user.getId()), null);
        return user;
    }

    /** 更新用户（显示名/状态/角色）。 */
    @Transactional
    public AdminUser update(Long id, UserUpdateCmd cmd) {
        AdminUser user = require(id);
        String previousStatus = user.getStatus();
        List<String> previousRoles = repository.roleCodes(id);
        if (cmd.displayName() != null) {
            user.setDisplayName(cmd.displayName());
        }
        if (cmd.email() != null) {
            user.setEmail(cmd.email());
        }
        if (cmd.description() != null) {
            user.setDescription(cmd.description());
        }
        if (cmd.status() != null) {
            user.setStatus(cmd.status());
        }
        repository.update(user);
        if (cmd.roles() != null) {
            List<String> codes = normalizeRoles(cmd.roles(), user.getIsPlatformAdmin(), user.getTenantId());
            rejectUnresolved(user.getTenantId(),
                    repository.replaceRoles(id, user.getTenantId(), codes));
        }
        user.setRoles(repository.roleCodes(id));
        boolean statusChanged = !Objects.equals(previousStatus, user.getStatus());
        boolean rolesChanged = !new HashSet<>(previousRoles).equals(new HashSet<>(user.getRoles()));
        if (statusChanged || rolesChanged) {
            sessionRevoker.revoke(user);
        }
        auditService.record(user.getTenantId(), "update", "user", String.valueOf(id), null);
        return user;
    }

    /** 重置密码（下次登录需改密）。 */
    @Transactional
    public void resetPassword(Long id, String newPassword) {
        AdminUser user = require(id);
        user.setPasswordHash(passwordHasher.hash(newPassword));
        user.setMustChangePassword(true);
        repository.update(user);
        sessionRevoker.revoke(user);
        auditService.record(user.getTenantId(), "reset-password", "user", String.valueOf(id), null);
    }

    /** 覆盖角色。 */
    @Transactional
    public AdminUser assignRoles(Long id, List<String> roles) {
        AdminUser user = require(id);
        List<String> codes = normalizeRoles(roles, user.getIsPlatformAdmin(), user.getTenantId());
        rejectUnresolved(user.getTenantId(), repository.replaceRoles(id, user.getTenantId(), codes));
        user.setRoles(repository.roleCodes(id));
        sessionRevoker.revoke(user);
        auditService.record(user.getTenantId(), "assign-roles", "user", String.valueOf(id), null);
        return user;
    }

    /** 启用/禁用（保护最后一个平台管理员与自身）。 */
    @Transactional
    public AdminUser setStatus(Long id, String status) {
        AdminUser user = require(id);
        if (!AdminUser.STATUS_ACTIVE.equals(status)) {
            protect(user, "禁用");
        }
        String previousStatus = user.getStatus();
        user.setStatus(status);
        repository.update(user);
        if (!Objects.equals(previousStatus, status)) {
            sessionRevoker.revoke(user);
        }
        auditService.record(user.getTenantId(), AdminUser.STATUS_ACTIVE.equals(status)
                ? "enable" : "disable", "user", String.valueOf(id), null);
        user.setRoles(repository.roleCodes(id));
        return user;
    }

    /** 删除（软删，保护最后一个平台管理员与自身）。 */
    @Transactional
    public void delete(Long id) {
        AdminUser user = require(id);
        protect(user, "删除");
        repository.softDelete(id);
        sessionRevoker.revoke(user);
        auditService.record(user.getTenantId(), "delete", "user", String.valueOf(id), null);
    }

    /** 登录校验（兼容旧调用：按租户 ID）。 */
    @Transactional
    public VerifyResult verify(long tenantId, String username, String password) {
        return verify(tenantId, null, null, username, password);
    }

    /**
     * 登录校验（供网关内部调用）。
     *
     * <p>tenantCode/tenantDomain 优先于 tenantId；解析失败或租户停用一律按登录失败处理。</p>
     */
    @Transactional
    public VerifyResult verify(long tenantId, String tenantCode, String tenantDomain,
                               String username, String password) {
        Long resolvedTenantId = resolveLoginTenant(tenantId, tenantCode, tenantDomain);
        if (resolvedTenantId == null) {
            auditService.recordActor(tenantId, username, "login-failed", "auth", username,
                    "{\"reason\":\"tenant unresolved\"}");
            return null;
        }
        AdminUser user = repository.findByUsername(resolvedTenantId, username).orElse(null);
        if (user == null || !user.isActive()
                || !passwordHasher.matches(password, user.getPasswordHash())) {
            auditService.recordActor(resolvedTenantId, username, "login-failed", "auth", username, null);
            return null;
        }
        user.markLogin();
        repository.update(user);
        auditService.recordActor(user.getTenantId(), user.getUsername(), "login", "auth",
                String.valueOf(user.getId()), null);
        return new VerifyResult(user.getId(), user.getUsername(), resolveRole(user),
                user.getTenantId(), Boolean.TRUE.equals(user.getMustChangePassword()));
    }

    /**
     * 解析登录租户：编码 > 域名 > 默认租户 ID。
     *
     * @return 启用中的租户 ID；不存在或停用返回 null
     */
    private Long resolveLoginTenant(long tenantId, String tenantCode, String tenantDomain) {
        Tenant tenant;
        if (tenantCode != null && !tenantCode.isBlank()) {
            tenant = tenantRepository.findByCode(tenantCode.trim()).orElse(null);
        } else if (tenantDomain != null && !tenantDomain.isBlank()) {
            tenant = tenantRepository.findByDomain(tenantDomain.trim().toLowerCase(java.util.Locale.ROOT))
                    .orElse(null);
        } else {
            tenant = tenantRepository.findById(tenantId).orElse(null);
        }
        if (tenant == null || !Tenant.STATUS_ACTIVE.equals(tenant.getStatus())) {
            return null;
        }
        return tenant.getId();
    }

    /** 按 ID 查询（装配角色）。 */
    public AdminUser detail(Long id) {
        AdminUser user = require(id);
        user.setRoles(repository.roleCodes(id));
        return user;
    }

    private String resolveRole(AdminUser user) {
        if (Boolean.TRUE.equals(user.getIsPlatformAdmin())) {
            return RoleCodes.PLATFORM_ADMIN;
        }
        List<String> codes = repository.roleCodes(user.getId());
        return codes.isEmpty() ? RoleCodes.OBSERVER : codes.get(0);
    }

    private List<String> normalizeRoles(List<String> roles, Boolean platformAdmin, long tenantId) {
        if (roles != null && !roles.isEmpty()) {
            return roles;
        }
        if (Boolean.TRUE.equals(platformAdmin)) {
            return List.of(RoleCodes.PLATFORM_ADMIN);
        }
        // 未选角色：优先租户默认角色，否则 OBSERVER
        String defaultRole = tenantRepository.findById(tenantId)
                .map(Tenant::getDefaultRole).orElse(null);
        return defaultRole == null || defaultRole.isBlank()
                ? List.of(RoleCodes.OBSERVER) : List.of(defaultRole);
    }

    /** 存在未识别角色码时抛出 400。 */
    private void rejectUnresolved(long tenantId, List<String> unresolved) {
        if (unresolved != null && !unresolved.isEmpty()) {
            throw new BizException(ErrorCode.INVALID_PARAM,
                    "角色不存在（租户 " + tenantId + "）: " + String.join(", ", unresolved));
        }
    }

    private long resolveTenant(Long requested) {
        if (UserContext.isPlatformAdmin() || UserContext.get() == null) {
            return requested == null ? 0L : requested;
        }
        Long own = UserContext.get().getTenantId();
        return own == null ? 0L : own;
    }

    /**
     * 修改当前用户密码（自助）。
     *
     * @param username 登录名（来自 JWT）
     * @param oldPassword 旧密码
     * @param newPassword 新密码
     * @throws BizException 用户不存在/旧密码错误 40000
     */
    @Transactional
    public void changePassword(String username, String oldPassword, String newPassword) {
        long tenantId = com.maas.common.core.tenant.TenantContext.getTenantId();
        AdminUser user = repository.findByUsername(tenantId, username)
                .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "用户不存在"));
        if (!passwordHasher.matches(oldPassword, user.getPasswordHash())) {
            throw new BizException(ErrorCode.INVALID_PARAM, "旧密码错误");
        }
        user.setPasswordHash(passwordHasher.hash(newPassword));
        user.setMustChangePassword(false);
        repository.update(user);
        sessionRevoker.revoke(user);
        auditService.record(user.getTenantId(), "change-password", "user",
                String.valueOf(user.getId()), null);
    }

    /** 保护最后一个平台管理员与当前登录者自身。 */
    private void protect(AdminUser user, String action) {
        if (Boolean.TRUE.equals(user.getIsPlatformAdmin())
                && repository.countActivePlatformAdmins() <= 1) {
            throw new BizException(ErrorCode.INVALID_PARAM, "不可" + action + "最后一个平台管理员");
        }
        UserContext context = UserContext.get();
        if (context != null && context.getUserId() != null
                && context.getUserId().equals(user.getUsername())) {
            throw new BizException(ErrorCode.INVALID_PARAM, "不可" + action + "当前登录账号");
        }
    }

    private AdminUser require(Long id) {
        return repository.findById(id)
                .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "用户不存在"));
    }
}
