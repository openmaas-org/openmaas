/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.admin.app.service;

import com.maas.admin.app.dto.TenantCreateCmd;
import com.maas.admin.app.dto.TenantUpdateCmd;
import com.maas.admin.domain.entity.Tenant;
import com.maas.admin.domain.repository.TenantRepository;
import com.maas.common.core.error.ErrorCode;
import com.maas.common.core.exception.BizException;
import com.maas.common.core.result.PageResult;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 租户服务。
 *
 * <p>分层：app。仅平台管理员可操作（由控制器 {@code @RequireRole} 约束）。</p>
 */
@Service
public class TenantService {

    private final TenantRepository repository;
    private final AuditService auditService;

    public TenantService(TenantRepository repository, AuditService auditService) {
        this.repository = repository;
        this.auditService = auditService;
    }

    /** 分页。 */
    public PageResult<Tenant> page(String keyword, String status, long page, long size) {
        return repository.page(keyword, status, page, size);
    }

    /** 租户选项（平台管理员=全部；租户管理员=本租户）。 */
    public java.util.List<Tenant> options() {
        if (com.maas.common.web.security.UserContext.isPlatformAdmin()) {
            return repository.page(null, null, 1, 1000).records();
        }
        Long own = com.maas.common.web.security.UserContext.get() == null
                ? null : com.maas.common.web.security.UserContext.get().getTenantId();
        return repository.findById(own == null ? 0L : own).map(java.util.List::of)
                .orElse(java.util.List.of());
    }

    /** 启用/禁用（默认租户不可停用）。 */
    @Transactional
    public Tenant setStatus(Long id, String status) {
        Tenant tenant = detail(id);
        requireValidStatus(status);
        if (id != null && id == 0L && !Tenant.STATUS_ACTIVE.equals(status)) {
            throw new BizException(ErrorCode.INVALID_PARAM, "默认租户不可停用");
        }
        tenant.setStatus(status);
        repository.update(tenant);
        auditService.record(0L, Tenant.STATUS_ACTIVE.equals(status) ? "enable" : "disable",
                "tenant", String.valueOf(id), null);
        return tenant;
    }

    /** 归一化登录域名：去空格、小写、空值置空。 */
    private String normalizeDomain(String domain) {
        if (domain == null || domain.isBlank()) {
            return null;
        }
        return domain.trim().toLowerCase(java.util.Locale.ROOT);
    }

    /** 校验租户状态取值。 */
    private void requireValidStatus(String status) {
        if (!Tenant.STATUS_ACTIVE.equals(status) && !Tenant.STATUS_DISABLED.equals(status)) {
            throw new BizException(ErrorCode.INVALID_PARAM, "非法租户状态: " + status);
        }
    }

    /** 删除（软删）。 */
    @Transactional
    public void delete(Long id) {
        if (id != null && id == 0L) {
            throw new BizException(ErrorCode.INVALID_PARAM, "默认租户不可删除");
        }
        detail(id);
        repository.softDelete(id);
        auditService.record(0L, "delete", "tenant", String.valueOf(id), null);
    }

    /** 详情。 */
    public Tenant detail(Long id) {
        return repository.findById(id)
                .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "租户不存在"));
    }

    /** 创建。 */
    @Transactional
    public Tenant create(TenantCreateCmd cmd) {
        if (repository.findByCode(cmd.code()).isPresent()) {
            throw new BizException(ErrorCode.INVALID_PARAM, "租户编码已存在");
        }
        String domain = normalizeDomain(cmd.domain());
        if (domain != null && repository.findByDomain(domain).isPresent()) {
            throw new BizException(ErrorCode.INVALID_PARAM, "租户域名已存在");
        }
        Tenant tenant = new Tenant();
        tenant.setCode(cmd.code().trim());
        tenant.setDomain(domain);
        tenant.setName(cmd.name().trim());
        tenant.setDescription(cmd.description());
        tenant.setStatus(Tenant.STATUS_ACTIVE);
        tenant.setQuotaJson(cmd.quotaJson());
        tenant.setDefaultRole(cmd.defaultRole());
        repository.save(tenant);
        auditService.record(0L, "create", "tenant", String.valueOf(tenant.getId()), null);
        return tenant;
    }

    /** 更新。 */
    @Transactional
    public Tenant update(Long id, TenantUpdateCmd cmd) {
        Tenant tenant = detail(id);
        if (cmd.name() != null) {
            tenant.setName(cmd.name());
        }
        if (cmd.domain() != null) {
            String domain = normalizeDomain(cmd.domain());
            if (domain != null) {
                repository.findByDomain(domain).ifPresent(existing -> {
                    if (!existing.getId().equals(id)) {
                        throw new BizException(ErrorCode.INVALID_PARAM, "租户域名已存在");
                    }
                });
            }
            tenant.setDomain(domain);
        }
        if (cmd.status() != null) {
            requireValidStatus(cmd.status());
            if (id != null && id == 0L && !Tenant.STATUS_ACTIVE.equals(cmd.status())) {
                throw new BizException(ErrorCode.INVALID_PARAM, "默认租户不可停用");
            }
            tenant.setStatus(cmd.status());
        }
        if (cmd.quotaJson() != null) {
            tenant.setQuotaJson(cmd.quotaJson());
        }
        if (cmd.description() != null) {
            tenant.setDescription(cmd.description());
        }
        if (cmd.defaultRole() != null) {
            tenant.setDefaultRole(cmd.defaultRole());
        }
        repository.update(tenant);
        auditService.record(0L, "update", "tenant", String.valueOf(id), null);
        return tenant;
    }
}
