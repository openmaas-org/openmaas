/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.serving.app.service;

import com.maas.common.core.audit.AuditUser;
import com.maas.common.core.error.ErrorCode;
import com.maas.common.core.exception.BizException;
import com.maas.common.core.tenant.TenantContext;
import com.maas.serving.app.support.InferenceOpenAiSupport;
import com.maas.serving.domain.entity.InferenceModelAlias;
import com.maas.serving.domain.repository.InferenceInstanceRepository;
import com.maas.serving.domain.repository.InferenceModelAliasRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * 逻辑模型别名服务。
 *
 * <p>分层：app。别名是 OpenAI 入口的稳定模型标识，映射到端点或路由。</p>
 */
@Service
public class InferenceModelAliasService {

    private final InferenceModelAliasRepository aliasRepository;
    private final InferenceInstanceRepository instanceRepository;
    private final InferenceRouteService routeService;

    public InferenceModelAliasService(InferenceModelAliasRepository aliasRepository,
                                      InferenceInstanceRepository instanceRepository,
                                      InferenceRouteService routeService) {
        this.aliasRepository = aliasRepository;
        this.instanceRepository = instanceRepository;
        this.routeService = routeService;
    }

    /**
     * 创建别名。
     *
     * @param alias       逻辑模型别名
     * @param targetType  endpoint/route
     * @param targetId    目标 ID
     * @param description 说明
     * @return 新建别名
     */
    @Transactional
    public InferenceModelAlias create(String alias, String targetType, Long targetId,
                                      String description) {
        long tenantId = TenantContext.getTenantId();
        String normalizedAlias = InferenceOpenAiSupport.normalizeAlias(alias);
        String normalizedType = InferenceOpenAiSupport.normalizeTargetType(targetType);
        aliasRepository.findByAlias(tenantId, normalizedAlias).ifPresent(existing -> {
            throw new BizException(ErrorCode.INVALID_PARAM, "模型别名已存在: " + normalizedAlias);
        });
        requireTarget(normalizedType, targetId);
        InferenceModelAlias entity = new InferenceModelAlias();
        entity.setTenantId(tenantId);
        entity.setAlias(normalizedAlias);
        entity.setTargetType(normalizedType);
        entity.setTargetId(targetId);
        entity.setDescription(description);
        entity.setEnabled(true);
        entity.setCreatedBy(AuditUser.current());
        return aliasRepository.save(entity);
    }

    /**
     * 更新别名元数据/目标。
     *
     * @param id         别名 ID
     * @param description 说明，可空
     * @param enabled    是否启用，可空
     * @param targetType 目标类型，可空
     * @param targetId   目标 ID，可空
     * @return 更新后的别名
     */
    @Transactional
    public InferenceModelAlias update(Long id, String description, Boolean enabled,
                                      String targetType, Long targetId) {
        long tenantId = TenantContext.getTenantId();
        InferenceModelAlias entity = require(tenantId, id);
        String nextType = targetType == null ? entity.getTargetType()
                : InferenceOpenAiSupport.normalizeTargetType(targetType);
        Long nextTarget = targetId == null ? entity.getTargetId() : targetId;
        if (targetId != null || targetType != null) {
            requireTarget(nextType, nextTarget);
        }
        entity.update(description, enabled, nextType, nextTarget);
        aliasRepository.update(entity);
        return entity;
    }

    /** 删除别名。 */
    @Transactional
    public void delete(Long id) {
        long tenantId = TenantContext.getTenantId();
        require(tenantId, id);
        aliasRepository.delete(tenantId, id);
    }

    /** 当前租户别名列表。 */
    public List<InferenceModelAlias> list() {
        return aliasRepository.list(TenantContext.getTenantId());
    }

    /**
     * 解析 OpenAI 请求 model 字段到端点/路由目标。
     *
     * @param tenantId 租户 ID
     * @param rawAlias 模型别名
     * @return 目标
     */
    public Resolved resolve(Long tenantId, String rawAlias) {
        String alias = InferenceOpenAiSupport.normalizeAlias(rawAlias);
        InferenceModelAlias entity = aliasRepository.findByAlias(tenantId, alias)
                .filter(InferenceModelAlias::isEnabled)
                .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "模型不存在: " + alias));
        requireTargetForModel(entity.getTargetType(), entity.getTargetId(), alias);
        return new Resolved(alias, entity.getTargetType(), entity.getTargetId());
    }

    private InferenceModelAlias require(long tenantId, Long id) {
        return aliasRepository.findById(tenantId, id)
                .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "模型别名不存在: " + id));
    }

    private void requireTarget(String targetType, Long targetId) {
        if (targetId == null) {
            throw new BizException(ErrorCode.INVALID_PARAM, "targetId 不能为空");
        }
        if (InferenceModelAlias.TARGET_ENDPOINT.equals(targetType)) {
            instanceRepository.findById(targetId)
                    .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND,
                            "推理端点不存在: " + targetId));
            return;
        }
        routeService.get(targetId);
    }

    private void requireTargetForModel(String targetType, Long targetId, String alias) {
        if (InferenceModelAlias.TARGET_ENDPOINT.equals(targetType)) {
            if (instanceRepository.findById(targetId).isEmpty()) {
                throw new BizException(ErrorCode.NOT_FOUND, "模型不存在: " + alias);
            }
            return;
        }
        try {
            routeService.get(targetId);
        } catch (BizException ex) {
            throw new BizException(ErrorCode.NOT_FOUND, "模型不存在: " + alias);
        }
    }

    /** 别名解析目标。 */
    public record Resolved(String alias, String targetType, Long targetId) {
        /** 是否指向直接端点。 */
        public boolean endpoint() {
            return InferenceModelAlias.TARGET_ENDPOINT.equals(targetType);
        }
    }
}
