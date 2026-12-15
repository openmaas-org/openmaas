/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.serving.app.service;

import com.maas.common.core.audit.AuditUser;
import com.maas.common.core.tenant.TenantContext;
import com.maas.serving.domain.entity.InferenceInstance;
import com.maas.serving.domain.repository.InferenceVersionRepository;
import com.maas.serving.domain.vo.InferenceEndpointVersion;
import org.springframework.stereotype.Service;

import java.time.OffsetDateTime;
import java.util.List;

/**
 * 推理端点版本历史服务。
 *
 * <p>分层：app。记录 create/rollback/load_lora/unload_lora 的版本切换。</p>
 */
@Service
public class InferenceVersionService {

    private final InferenceVersionRepository versionRepository;

    public InferenceVersionService(InferenceVersionRepository versionRepository) {
        this.versionRepository = versionRepository;
    }

    /**
     * 记录版本切换。
     *
     * @param instance 端点实例
     * @param action   动作：create/rollback/load_lora/unload_lora
     */
    public void record(InferenceInstance instance, String action) {
        versionRepository.save(new InferenceEndpointVersion(
                null,
                TenantContext.getTenantId(),
                instance.getId(),
                instance.getArtifactId(),
                instance.getBaseModelId(),
                instance.getEngine() == null ? null : instance.getEngine().wire(),
                instance.getLoraName(),
                action,
                AuditUser.current(),
                OffsetDateTime.now()));
    }

    /**
     * 查询端点版本历史。
     *
     * @param endpointId 端点 ID
     * @return 版本列表（时间倒序）
     */
    public List<InferenceEndpointVersion> list(Long endpointId) {
        return versionRepository.findByEndpointId(endpointId);
    }
}
