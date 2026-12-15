/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.pipeline.app.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.maas.common.core.error.ErrorCode;
import com.maas.common.core.exception.BizException;
import com.maas.common.core.tenant.TenantContext;
import com.maas.common.web.security.UserContext;
import com.maas.pipeline.adapter.web.dto.PipelineTemplateRequest;
import com.maas.pipeline.adapter.web.dto.PipelineTemplateResponse;
import com.maas.pipeline.domain.entity.PipelineTemplate;
import com.maas.pipeline.domain.repository.PipelineTemplateRepository;
import com.maas.pipeline.domain.vo.PipelinePathType;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * 流水线用户模板服务。
 *
 * <p>分层：app。PRIVATE 仅创建人可见，TENANT 租户内共享。</p>
 */
@Service
public class PipelineTemplateService {

    private final PipelineTemplateRepository repository;
    private final ObjectMapper objectMapper;

    public PipelineTemplateService(PipelineTemplateRepository repository, ObjectMapper objectMapper) {
        this.repository = repository;
        this.objectMapper = objectMapper;
    }

    /** 创建模板。 */
    @Transactional
    public PipelineTemplateResponse create(PipelineTemplateRequest request) {
        String name = request.name().trim();
        if (repository.findByName(name).isPresent()) {
            throw new BizException(ErrorCode.INVALID_PARAM, "模板名称已存在: " + name);
        }
        PipelineTemplate template = new PipelineTemplate();
        template.setTenantId(TenantContext.getTenantId());
        template.setName(name);
        template.setPathType(parsePath(request.pathType()));
        template.setTemplateKey(blankToNull(request.templateKey()));
        template.setConfigJson(json(request));
        template.setVisibility(visibility(request.visibility()));
        template.setVersion(1);
        template.setCreatedBy(currentUserId());
        return toResponse(repository.save(template));
    }

    /** 更新模板。 */
    @Transactional
    public PipelineTemplateResponse update(Long id, PipelineTemplateRequest request) {
        PipelineTemplate template = requireVisible(id);
        assertOwner(template);
        String name = request.name().trim();
        repository.findByName(name).ifPresent(found -> {
            if (!found.getId().equals(id)) {
                throw new BizException(ErrorCode.INVALID_PARAM, "模板名称已存在: " + name);
            }
        });
        template.setName(name);
        template.setPathType(parsePath(request.pathType()));
        template.setTemplateKey(blankToNull(request.templateKey()));
        template.setConfigJson(json(request));
        template.setVisibility(visibility(request.visibility()));
        template.setVersion(Math.max(1, template.getVersion()) + 1);
        repository.update(template);
        return toResponse(template);
    }

    /** 查询可见模板。 */
    public List<PipelineTemplateResponse> list(String keyword, int limit) {
        List<PipelineTemplate> templates = UserContext.isPlatformAdmin()
                ? repository.listVisibleForAdmin(TenantContext.getTenantId(), keyword, limit)
                : repository.listVisible(TenantContext.getTenantId(), currentUserId(), keyword, limit);
        return templates.stream().map(this::toResponse).toList();
    }

    /** 查询模板详情。 */
    public PipelineTemplateResponse detail(Long id) {
        return toResponse(requireVisible(id));
    }

    /** 删除模板。 */
    @Transactional
    public void delete(Long id) {
        PipelineTemplate template = requireVisible(id);
        assertOwner(template);
        repository.delete(id);
    }

    private PipelineTemplate requireVisible(Long id) {
        PipelineTemplate template = repository.findAnyById(id)
                .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "模板不存在"));
        Long userId = currentUserId();
        boolean sameTenant = java.util.Objects.equals(template.getTenantId(), TenantContext.getTenantId());
        if (UserContext.isPlatformAdmin() && (sameTenant || "GLOBAL".equals(template.getVisibility()))) {
            return template;
        }
        boolean visible = "GLOBAL".equals(template.getVisibility())
                || (sameTenant && "TENANT".equals(template.getVisibility()))
                || (sameTenant && userId != null && userId.equals(template.getCreatedBy()));
        if (!visible) {
            throw new BizException(ErrorCode.NOT_FOUND, "模板不存在");
        }
        return template;
    }

    private void assertOwner(PipelineTemplate template) {
        if (UserContext.isPlatformAdmin()) {
            return;
        }
        Long userId = currentUserId();
        if (userId == null || !userId.equals(template.getCreatedBy())) {
            throw new BizException(ErrorCode.FORBIDDEN, "仅创建人可修改模板");
        }
    }

    private String json(PipelineTemplateRequest request) {
        try {
            return objectMapper.writeValueAsString(request.config() == null
                    ? java.util.Map.of() : request.config());
        } catch (Exception ex) {  // noqa: BLE001
            throw new BizException(ErrorCode.INVALID_PARAM, "模板配置不合法");
        }
    }

    private static String parsePath(String value) {
        try {
            return PipelinePathType.fromWire(value).wire();
        } catch (IllegalArgumentException ex) {
            throw new BizException(ErrorCode.INVALID_PARAM, "不支持的路径类型: " + value);
        }
    }

    private static String visibility(String value) {
        String normalized = value == null || value.isBlank() ? "PRIVATE" : value.trim().toUpperCase();
        if (!"PRIVATE".equals(normalized) && !"TENANT".equals(normalized)
                && !"GLOBAL".equals(normalized)) {
            throw new BizException(ErrorCode.INVALID_PARAM, "visibility 仅支持 PRIVATE/TENANT/GLOBAL");
        }
        if ("GLOBAL".equals(normalized) && !UserContext.isPlatformAdmin()) {
            throw new BizException(ErrorCode.FORBIDDEN, "仅平台管理员可创建全局共享模板");
        }
        return normalized;
    }

    private static Long currentUserId() {
        UserContext context = UserContext.get();
        if (context == null || context.getUserId() == null) {
            return null;
        }
        try {
            return Long.parseLong(context.getUserId());
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private PipelineTemplateResponse toResponse(PipelineTemplate template) {
        return new PipelineTemplateResponse(template.getId(), template.getName(), template.getPathType(),
                template.getTemplateKey(), template.getConfigJson(), template.getVisibility(),
                template.getVersion(), template.getCreatedBy(), template.getCreatedAt(), template.getUpdatedAt());
    }
}
