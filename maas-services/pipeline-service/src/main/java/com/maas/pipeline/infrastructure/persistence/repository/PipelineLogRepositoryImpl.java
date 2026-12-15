/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.pipeline.infrastructure.persistence.repository;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.maas.common.core.tenant.TenantContext;
import com.maas.common.mybatis.SearchText;
import com.maas.pipeline.domain.entity.PipelineRunLog;
import com.maas.pipeline.domain.repository.PipelineLogRepository;
import com.maas.pipeline.infrastructure.persistence.mapper.PipelineLogMapper;
import com.maas.pipeline.infrastructure.persistence.po.PipelineLogPO;
import org.springframework.stereotype.Repository;

import java.time.OffsetDateTime;
import java.util.List;

/**
 * 流水线日志仓储实现。
 *
 * <p>分层：infrastructure。</p>
 */
@Repository
public class PipelineLogRepositoryImpl implements PipelineLogRepository {

    private final PipelineLogMapper mapper;

    public PipelineLogRepositoryImpl(PipelineLogMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public PipelineRunLog append(PipelineRunLog log) {
        PipelineLogPO po = new PipelineLogPO();
        po.setTenantId(TenantContext.getTenantId());
        po.setRunId(log.getRunId());
        po.setStageKey(log.getStageKey());
        po.setSeq(mapper.nextSeq(log.getRunId(), TenantContext.getTenantId()));
        po.setLine(log.getLine());
        po.setCreatedAt(OffsetDateTime.now());
        mapper.insert(po);
        return toDomain(po);
    }

    @Override
    public List<PipelineRunLog> listAfter(String runId, String stageKey, long after, int limit) {
        LambdaQueryWrapper<PipelineLogPO> wrapper = new LambdaQueryWrapper<PipelineLogPO>()
                .eq(PipelineLogPO::getRunId, runId)
                .gt(PipelineLogPO::getSeq, after)
                .eq(stageKey != null && !stageKey.isBlank(), PipelineLogPO::getStageKey, stageKey)
                .orderByAsc(PipelineLogPO::getSeq)
                .last("limit " + Math.max(1, Math.min(500, limit)));
        return mapper.selectList(wrapper).stream().map(this::toDomain).toList();
    }

    @Override
    public List<PipelineRunLog> search(String runId, String keyword, int limit) {
        LambdaQueryWrapper<PipelineLogPO> wrapper = new LambdaQueryWrapper<PipelineLogPO>()
                .eq(PipelineLogPO::getRunId, runId);
        String[] terms = keyword.trim().split("\\s+");
        for (int i = 0; i < Math.min(terms.length, 5); i++) {
            if (!terms[i].isBlank()) {
                wrapper.apply("line ILIKE {0}", SearchText.contains(terms[i]));
            }
        }
        wrapper.orderByAsc(PipelineLogPO::getSeq)
                .last("limit " + Math.max(1, Math.min(500, limit)));
        return mapper.selectList(wrapper).stream().map(this::toDomain).toList();
    }

    @Override
    public List<PipelineRunLog> listBefore(OffsetDateTime cutoff, int limit) {
        return mapper.selectList(new LambdaQueryWrapper<PipelineLogPO>()
                        .lt(PipelineLogPO::getCreatedAt, cutoff)
                        .orderByAsc(PipelineLogPO::getCreatedAt)
                        .last("limit " + Math.max(1, Math.min(5000, limit))))
                .stream().map(this::toDomain).toList();
    }

    @Override
    public int deleteByIds(List<Long> ids) {
        return ids == null || ids.isEmpty() ? 0 : mapper.deleteBatchIds(ids);
    }

    private PipelineRunLog toDomain(PipelineLogPO po) {
        PipelineRunLog log = new PipelineRunLog();
        log.setId(po.getId());
        log.setTenantId(po.getTenantId());
        log.setRunId(po.getRunId());
        log.setStageKey(po.getStageKey());
        log.setSeq(po.getSeq() == null ? 0 : po.getSeq());
        log.setLine(po.getLine());
        log.setCreatedAt(po.getCreatedAt());
        return log;
    }
}
