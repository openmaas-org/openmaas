/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.pipeline.infrastructure.persistence.repository;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.maas.common.core.tenant.TenantContext;
import com.maas.pipeline.domain.entity.PipelineStageEvent;
import com.maas.pipeline.domain.repository.PipelineEventRepository;
import com.maas.pipeline.domain.vo.PipelineEventType;
import com.maas.pipeline.infrastructure.persistence.mapper.PipelineEventMapper;
import com.maas.pipeline.infrastructure.persistence.po.PipelineEventPO;
import org.springframework.stereotype.Repository;

import java.time.OffsetDateTime;
import java.util.List;

/**
 * 流水线事件仓储实现。
 *
 * <p>分层：infrastructure。</p>
 */
@Repository
public class PipelineEventRepositoryImpl implements PipelineEventRepository {

    private final PipelineEventMapper mapper;

    public PipelineEventRepositoryImpl(PipelineEventMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public PipelineStageEvent append(PipelineStageEvent event) {
        PipelineEventPO po = toPO(event);
        po.setTenantId(TenantContext.getTenantId());
        po.setSeq(mapper.nextSeq(event.getRunId(), TenantContext.getTenantId()));
        po.setCreatedAt(OffsetDateTime.now());
        mapper.insert(po);
        return toDomain(po);
    }

    @Override
    public List<PipelineStageEvent> listAfter(String runId, long after, int limit) {
        return mapper.selectList(new LambdaQueryWrapper<PipelineEventPO>()
                        .eq(PipelineEventPO::getRunId, runId)
                        .gt(PipelineEventPO::getSeq, after)
                        .orderByAsc(PipelineEventPO::getSeq)
                        .last("limit " + Math.max(1, Math.min(500, limit))))
                .stream().map(this::toDomain).toList();
    }

    private PipelineEventPO toPO(PipelineStageEvent event) {
        PipelineEventPO po = new PipelineEventPO();
        po.setRunId(event.getRunId());
        po.setStageKey(event.getStageKey());
        po.setType(event.getType() == null ? null : event.getType().name());
        po.setPayloadJson(event.getPayloadJson());
        po.setActor(event.getActor());
        return po;
    }

    private PipelineStageEvent toDomain(PipelineEventPO po) {
        PipelineStageEvent event = new PipelineStageEvent();
        event.setId(po.getId());
        event.setTenantId(po.getTenantId());
        event.setRunId(po.getRunId());
        event.setStageKey(po.getStageKey());
        event.setSeq(po.getSeq() == null ? 0 : po.getSeq());
        event.setType(po.getType() == null ? null : PipelineEventType.valueOf(po.getType()));
        event.setPayloadJson(po.getPayloadJson());
        event.setActor(po.getActor());
        event.setCreatedAt(po.getCreatedAt());
        return event;
    }
}
