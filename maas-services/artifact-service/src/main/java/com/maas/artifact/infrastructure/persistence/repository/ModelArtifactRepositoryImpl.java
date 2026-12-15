/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.artifact.infrastructure.persistence.repository;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.maas.artifact.domain.entity.ModelArtifact;
import com.maas.artifact.domain.repository.ModelArtifactRepository;
import com.maas.artifact.domain.vo.ArtifactQuery;
import com.maas.artifact.infrastructure.persistence.converter.ModelArtifactConverter;
import com.maas.artifact.infrastructure.persistence.mapper.ModelArtifactMapper;
import com.maas.artifact.infrastructure.persistence.po.ModelArtifactPO;
import com.maas.common.core.result.PageResult;
import com.maas.common.mybatis.SearchText;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

/**
 * 制品仓储实现。
 *
 * <p>分层：infrastructure。</p>
 */
@Repository
public class ModelArtifactRepositoryImpl implements ModelArtifactRepository {

    private final ModelArtifactMapper mapper;

    public ModelArtifactRepositoryImpl(ModelArtifactMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public Optional<ModelArtifact> findById(Long id) {
        return Optional.ofNullable(ModelArtifactConverter.toDomain(mapper.selectById(id)));
    }

    @Override
    public boolean existsByName(String name) {
        if (name == null || name.isBlank()) {
            return false;
        }
        Long count = mapper.selectCount(new LambdaQueryWrapper<ModelArtifactPO>()
                .eq(ModelArtifactPO::getName, name));
        return count != null && count > 0;
    }

    @Override
    public ModelArtifact save(ModelArtifact artifact) {
        ModelArtifactPO po = ModelArtifactConverter.toPO(artifact);
        mapper.insert(po);
        return ModelArtifactConverter.toDomain(po);
    }

    @Override
    public void update(ModelArtifact artifact) {
        mapper.updateById(ModelArtifactConverter.toPO(artifact));
    }

    @Override
    public PageResult<ModelArtifact> page(ArtifactQuery query, long page, long size) {
        LambdaQueryWrapper<ModelArtifactPO> wrapper = new LambdaQueryWrapper<>();
        String kw = SearchText.contains(query.keyword());
        wrapper.apply(kw != null, "name ILIKE {0}", kw)
                .eq(query.artifactType() != null, ModelArtifactPO::getArtifactType,
                        query.artifactType() == null ? null : query.artifactType().wire())
                .eq(query.stage() != null, ModelArtifactPO::getStage,
                        query.stage() == null ? null : query.stage().wire())
                .eq(query.status() != null, ModelArtifactPO::getStatus,
                        query.status() == null ? null : query.status().wire())
                .eq(query.baseModelId() != null, ModelArtifactPO::getBaseModelId,
                        query.baseModelId())
                .eq(query.sourceJobId() != null, ModelArtifactPO::getSourceJobId,
                        query.sourceJobId())
                .and("eval".equals(query.missing()), w -> w
                        .isNull(ModelArtifactPO::getEvalSummaryJson))
                .and("modelCard".equals(query.missing()), w -> w
                        .isNull(ModelArtifactPO::getModelCardJson))
                .and("any".equals(query.missing()), w -> w
                        .isNull(ModelArtifactPO::getEvalSummaryJson)
                        .or().isNull(ModelArtifactPO::getModelCardJson))
                .orderByDesc(ModelArtifactPO::getCreatedAt);
        Page<ModelArtifactPO> result = mapper.selectPage(new Page<>(page, size), wrapper);
        List<ModelArtifact> records = result.getRecords().stream()
                .map(ModelArtifactConverter::toDomain)
                .toList();
        return PageResult.of(result.getCurrent(), result.getSize(), result.getTotal(), records);
    }

    @Override
    public List<ModelArtifact> findTrainingRetentionCandidates(java.time.OffsetDateTime cutoff) {
        LambdaQueryWrapper<ModelArtifactPO> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(ModelArtifactPO::getSourceType, "training")
                .eq(ModelArtifactPO::getStage, "DEV")
                .in(ModelArtifactPO::getStatus, "registered", "available")
                .lt(ModelArtifactPO::getCreatedAt, cutoff)
                .orderByAsc(ModelArtifactPO::getCreatedAt);
        return mapper.selectList(wrapper).stream()
                .map(ModelArtifactConverter::toDomain)
                .toList();
    }

    @Override
    public boolean hasChildren(Long id) {
        if (id == null) {
            return false;
        }
        Long count = mapper.selectCount(new LambdaQueryWrapper<ModelArtifactPO>()
                .eq(ModelArtifactPO::getParentArtifactId, id));
        return count != null && count > 0;
    }

    @Override
    public void delete(Long id) {
        if (id != null) {
            mapper.deleteById(id);
        }
    }
}
