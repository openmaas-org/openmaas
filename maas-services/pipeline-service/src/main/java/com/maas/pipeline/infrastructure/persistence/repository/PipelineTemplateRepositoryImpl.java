/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.pipeline.infrastructure.persistence.repository;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.maas.common.mybatis.SearchText;
import com.maas.pipeline.domain.entity.PipelineTemplate;
import com.maas.pipeline.domain.repository.PipelineTemplateRepository;
import com.maas.pipeline.infrastructure.persistence.mapper.PipelineTemplateMapper;
import com.maas.pipeline.infrastructure.persistence.po.PipelineTemplatePO;
import org.springframework.stereotype.Repository;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;

/**
 * 流水线模板仓储实现。
 *
 * <p>分层：infrastructure。</p>
 */
@Repository
public class PipelineTemplateRepositoryImpl implements PipelineTemplateRepository {

    private final PipelineTemplateMapper mapper;

    public PipelineTemplateRepositoryImpl(PipelineTemplateMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public PipelineTemplate save(PipelineTemplate template) {
        PipelineTemplatePO po = toPO(template);
        po.setCreatedAt(OffsetDateTime.now());
        po.setUpdatedAt(OffsetDateTime.now());
        mapper.insert(po);
        return toDomain(po);
    }

    @Override
    public void update(PipelineTemplate template) {
        mapper.updateById(toPO(template));
    }

    @Override
    public Optional<PipelineTemplate> findByName(String name) {
        return mapper.selectList(new LambdaQueryWrapper<PipelineTemplatePO>()
                        .eq(PipelineTemplatePO::getName, name).last("limit 1"))
                .stream().findFirst().map(this::toDomain);
    }

    @Override
    public Optional<PipelineTemplate> findAnyById(Long id) {
        return Optional.ofNullable(mapper.selectAnyById(id)).map(this::toDomain);
    }

    @Override
    public List<PipelineTemplate> listVisible(Long tenantId, Long userId, String keyword, int limit) {
        return mapper.selectVisible(tenantId, userId, SearchText.contains(keyword),
                        Math.max(1, Math.min(200, limit))).stream()
                .map(this::toDomain).toList();
    }

    @Override
    public List<PipelineTemplate> listVisibleForAdmin(Long tenantId, String keyword, int limit) {
        return mapper.selectVisibleForAdmin(tenantId, SearchText.contains(keyword),
                        Math.max(1, Math.min(200, limit))).stream()
                .map(this::toDomain).toList();
    }

    @Override
    public void delete(Long id) {
        mapper.deleteById(id);
    }

    private PipelineTemplatePO toPO(PipelineTemplate source) {
        PipelineTemplatePO po = new PipelineTemplatePO();
        po.setId(source.getId());
        po.setTenantId(source.getTenantId());
        po.setName(source.getName());
        po.setPathType(source.getPathType());
        po.setTemplateKey(source.getTemplateKey());
        po.setConfigJson(source.getConfigJson());
        po.setVisibility(source.getVisibility());
        po.setVersion(source.getVersion() <= 0 ? 1 : source.getVersion());
        po.setCreatedBy(source.getCreatedBy());
        po.setCreatedAt(source.getCreatedAt());
        po.setUpdatedAt(OffsetDateTime.now());
        return po;
    }

    private PipelineTemplate toDomain(PipelineTemplatePO po) {
        PipelineTemplate target = new PipelineTemplate();
        target.setId(po.getId());
        target.setTenantId(po.getTenantId());
        target.setName(po.getName());
        target.setPathType(po.getPathType());
        target.setTemplateKey(po.getTemplateKey());
        target.setConfigJson(po.getConfigJson());
        target.setVisibility(po.getVisibility());
        target.setVersion(po.getVersion() == null ? 1 : po.getVersion());
        target.setCreatedBy(po.getCreatedBy());
        target.setCreatedAt(po.getCreatedAt());
        target.setUpdatedAt(po.getUpdatedAt());
        return target;
    }
}
