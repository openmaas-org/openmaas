/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.pipeline.infrastructure.persistence.repository;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.maas.pipeline.domain.entity.PipelineStage;
import com.maas.pipeline.domain.repository.PipelineStageRepository;
import com.maas.pipeline.infrastructure.persistence.converter.PipelineStageConverter;
import com.maas.pipeline.infrastructure.persistence.mapper.PipelineStageMapper;
import com.maas.pipeline.infrastructure.persistence.po.PipelineStagePO;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

/**
 * 流水线阶段仓储实现。
 *
 * <p>分层：infrastructure。</p>
 */
@Repository
public class PipelineStageRepositoryImpl implements PipelineStageRepository {

    private final PipelineStageMapper mapper;

    public PipelineStageRepositoryImpl(PipelineStageMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public PipelineStage save(PipelineStage stage) {
        PipelineStagePO po = PipelineStageConverter.toPO(stage);
        mapper.insert(po);
        return PipelineStageConverter.toDomain(po);
    }

    @Override
    public void update(PipelineStage stage) {
        mapper.updateById(PipelineStageConverter.toPO(stage));
    }

    @Override
    public List<PipelineStage> listByRunId(String runId) {
        return mapper.selectList(new LambdaQueryWrapper<PipelineStagePO>()
                        .eq(PipelineStagePO::getRunId, runId)
                        .orderByAsc(PipelineStagePO::getStageOrder))
                .stream().map(PipelineStageConverter::toDomain).toList();
    }

    @Override
    public Optional<PipelineStage> findByRunIdAndKey(String runId, String stageKey) {
        return mapper.selectList(new LambdaQueryWrapper<PipelineStagePO>()
                        .eq(PipelineStagePO::getRunId, runId)
                        .eq(PipelineStagePO::getStageKey, stageKey)
                        .last("limit 1"))
                .stream().findFirst().map(PipelineStageConverter::toDomain);
    }
}
