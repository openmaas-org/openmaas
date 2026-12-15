/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.image.infrastructure.persistence.repository;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.maas.common.core.result.PageResult;
import com.maas.common.core.tenant.TenantContext;
import com.maas.image.domain.repository.BuildTaskEventRepository;
import com.maas.image.domain.vo.BuildEventView;
import com.maas.image.infrastructure.persistence.mapper.BuildTaskEventMapper;
import com.maas.image.infrastructure.persistence.po.BuildTaskEventPO;
import org.springframework.stereotype.Repository;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** 构建事件仓储实现。 */
@Repository
public class BuildTaskEventRepositoryImpl implements BuildTaskEventRepository {

    private final BuildTaskEventMapper mapper;

    public BuildTaskEventRepositoryImpl(BuildTaskEventMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public void append(Long buildId, String type, String payloadJson) {
        BuildTaskEventPO po = new BuildTaskEventPO();
        po.setTenantId(TenantContext.getTenantId());
        po.setBuildId(buildId);
        po.setType(type);
        po.setPayload(payloadJson);
        po.setSequenceNumber(nextSequence(buildId));
        po.setCreatedAt(OffsetDateTime.now());
        mapper.insert(po);
    }

    @Override
    public void appendTransition(Long buildId, String fromState, String toState, String event,
                                 String operator, String detail, String eventId) {
        // 幂等：同一 eventId 不重复写
        if (eventId != null && !eventId.isBlank()) {
            Long exists = mapper.selectCount(new QueryWrapper<BuildTaskEventPO>()
                    .eq("build_id", buildId).eq("event_id", eventId));
            if (exists != null && exists > 0) {
                return;
            }
        }
        BuildTaskEventPO po = new BuildTaskEventPO();
        po.setTenantId(TenantContext.getTenantId());
        po.setBuildId(buildId);
        po.setType("state");
        po.setFromState(fromState);
        po.setToState(toState);
        po.setEvent(event);
        po.setOperator(operator);
        po.setDetail(detail);
        po.setEventId(eventId);
        po.setSequenceNumber(nextSequence(buildId));
        po.setCreatedAt(OffsetDateTime.now());
        mapper.insert(po);
    }

    /** 计算下一个 sequence（build_id 维度）。 */
    private Long nextSequence(Long buildId) {
        QueryWrapper<BuildTaskEventPO> q = new QueryWrapper<>();
        q.eq("build_id", buildId).isNotNull("sequence_number")
                .orderByDesc("sequence_number").last("limit 1");
        BuildTaskEventPO last = mapper.selectOne(q);
        return (last == null || last.getSequenceNumber() == null) ? 1L : last.getSequenceNumber() + 1;
    }

    @Override
    public List<BuildEventView> listAfter(Long buildId, long afterSequence, int limit) {
        QueryWrapper<BuildTaskEventPO> q = new QueryWrapper<>();
        q.eq("build_id", buildId).gt("sequence_number", afterSequence)
                .orderByAsc("sequence_number").last("limit " + Math.max(1, limit));
        return mapper.selectList(q).stream().map(BuildTaskEventRepositoryImpl::toView).toList();
    }

    private static BuildEventView toView(BuildTaskEventPO po) {
        return new BuildEventView(po.getId(), po.getBuildId(), po.getType(), po.getPayload(), po.getCreatedAt(),
                po.getFromState(), po.getToState(), po.getEvent(), po.getOperator(), po.getSequenceNumber());
    }

    @Override
    public PageResult<BuildEventView> page(Long buildId, long page, long size) {
        QueryWrapper<BuildTaskEventPO> q = new QueryWrapper<>();
        q.eq("build_id", buildId).orderByDesc("id");
        Page<BuildTaskEventPO> result = mapper.selectPage(new Page<>(page, size), q);
        List<BuildEventView> records = new ArrayList<>(result.getRecords().stream()
                .map(BuildTaskEventRepositoryImpl::toView)
                .toList());
        Collections.reverse(records);
        return PageResult.of(result.getCurrent(), result.getSize(), result.getTotal(), records);
    }
}
