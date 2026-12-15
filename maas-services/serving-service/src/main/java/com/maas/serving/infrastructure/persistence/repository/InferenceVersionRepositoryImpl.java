/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.serving.infrastructure.persistence.repository;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.maas.serving.domain.repository.InferenceVersionRepository;
import com.maas.serving.domain.vo.InferenceEndpointVersion;
import com.maas.serving.infrastructure.persistence.mapper.InferenceEndpointVersionMapper;
import com.maas.serving.infrastructure.persistence.po.InferenceEndpointVersionPO;
import org.springframework.stereotype.Repository;

import java.time.OffsetDateTime;
import java.util.List;

/**
 * 推理端点版本历史仓储实现。
 *
 * <p>分层：infrastructure。</p>
 */
@Repository
public class InferenceVersionRepositoryImpl implements InferenceVersionRepository {

    private final InferenceEndpointVersionMapper mapper;

    public InferenceVersionRepositoryImpl(InferenceEndpointVersionMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public InferenceEndpointVersion save(InferenceEndpointVersion version) {
        InferenceEndpointVersionPO po = toPO(version);
        mapper.insert(po);
        return toDomain(po);
    }

    @Override
    public List<InferenceEndpointVersion> findByEndpointId(Long endpointId) {
        LambdaQueryWrapper<InferenceEndpointVersionPO> wrapper =
                new LambdaQueryWrapper<InferenceEndpointVersionPO>()
                        .eq(InferenceEndpointVersionPO::getEndpointId, endpointId)
                        .orderByDesc(InferenceEndpointVersionPO::getCreatedAt)
                        .last("LIMIT 100");
        return mapper.selectList(wrapper).stream().map(this::toDomain).toList();
    }

    private InferenceEndpointVersionPO toPO(InferenceEndpointVersion version) {
        InferenceEndpointVersionPO po = new InferenceEndpointVersionPO();
        po.setId(version.id());
        po.setTenantId(version.tenantId());
        po.setEndpointId(version.endpointId());
        po.setArtifactId(version.artifactId());
        po.setBaseModelId(version.baseModelId());
        po.setEngine(version.engine());
        po.setLoraName(version.loraName());
        po.setAction(version.action());
        po.setOperator(version.operator());
        po.setCreatedAt(version.createdAt() == null ? OffsetDateTime.now() : version.createdAt());
        return po;
    }

    private InferenceEndpointVersion toDomain(InferenceEndpointVersionPO po) {
        return new InferenceEndpointVersion(
                po.getId(), po.getTenantId(), po.getEndpointId(), po.getArtifactId(),
                po.getBaseModelId(), po.getEngine(), po.getLoraName(), po.getAction(),
                po.getOperator(), po.getCreatedAt());
    }
}
