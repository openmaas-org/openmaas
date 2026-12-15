/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.training.infrastructure.persistence.repository;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.maas.training.domain.entity.PipelineRunArchive;
import com.maas.training.domain.repository.PipelineRunArchiveRepository;
import com.maas.training.infrastructure.persistence.mapper.PipelineRunArchiveMapper;
import com.maas.training.infrastructure.persistence.po.PipelineRunArchivePO;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

/**
 * 流水线运行归档仓储实现。
 *
 * <p>分层：infrastructure。租户过滤由 MyBatis 拦截器兜底。</p>
 */
@Repository
public class PipelineRunArchiveRepositoryImpl implements PipelineRunArchiveRepository {

    private final PipelineRunArchiveMapper mapper;

    public PipelineRunArchiveRepositoryImpl(PipelineRunArchiveMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public void upsert(Long tenantId, PipelineRunArchive archive) {
        mapper.upsert(tenantId, archive.getRunId(), archive.getStatus(), archive.getPayloadJson());
    }

    @Override
    public List<PipelineRunArchive> list(int limit) {
        return mapper.selectList(new LambdaQueryWrapper<PipelineRunArchivePO>()
                        .orderByDesc(PipelineRunArchivePO::getUpdatedAt)
                        .last("limit " + Math.max(1, Math.min(200, limit))))
                .stream().map(this::toDomain).toList();
    }

    @Override
    public Optional<PipelineRunArchive> find(String runId) {
        return mapper.selectList(new LambdaQueryWrapper<PipelineRunArchivePO>()
                        .eq(PipelineRunArchivePO::getRunId, runId)
                        .last("limit 1"))
                .stream().findFirst().map(this::toDomain);
    }

    private PipelineRunArchive toDomain(PipelineRunArchivePO po) {
        PipelineRunArchive row = new PipelineRunArchive();
        row.setRunId(po.getRunId());
        row.setStatus(po.getStatus());
        row.setPayloadJson(po.getPayloadJson());
        row.setCreatedAt(po.getCreatedAt());
        row.setUpdatedAt(po.getUpdatedAt());
        return row;
    }
}
