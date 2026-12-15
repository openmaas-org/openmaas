/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.training.infrastructure.persistence.repository;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.maas.common.core.result.PageResult;
import com.maas.training.domain.repository.TrainingJobStateEventRepository;
import com.maas.training.domain.vo.TrainingJobStateEvent;
import com.maas.training.infrastructure.persistence.mapper.TrainingJobStateEventMapper;
import com.maas.training.infrastructure.persistence.po.TrainingJobStateEventPO;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Repository;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * 状态事件仓储实现（ADR-0009 P5）。
 *
 * <p>分层：infrastructure。幂等键 {@code jobId:from:to:attempt} 唯一，重复插入忽略。</p>
 */
@Repository
public class TrainingJobStateEventStore implements TrainingJobStateEventRepository {

    private static final Logger log = LoggerFactory.getLogger(TrainingJobStateEventStore.class);

    private final TrainingJobStateEventMapper mapper;

    public TrainingJobStateEventStore(TrainingJobStateEventMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public void append(Long jobId, Long tenantId, String fromState, String toState,
                       String reason, String actor, Integer attempt) {
        TrainingJobStateEventPO po = new TrainingJobStateEventPO();
        po.setTenantId(tenantId);
        po.setJobId(jobId);
        po.setFromState(fromState);
        po.setToState(toState);
        po.setReason(reason);
        po.setActor(actor);
        po.setAttempt(attempt);
        po.setIdemKey(jobId + ":" + fromState + ":" + toState + ":" + attempt);
        po.setCreatedAt(OffsetDateTime.now());
        try {
            mapper.insert(po);
        } catch (DuplicateKeyException ex) {  // 重复事件幂等忽略
            log.debug("[JOB STATE EVENT] duplicate ignored job={} {}->{}", jobId, fromState, toState);
        }
    }

    @Override
    public PageResult<TrainingJobStateEvent> pageByJob(Long jobId, long page, long size) {
        QueryWrapper<TrainingJobStateEventPO> q = new QueryWrapper<>();
        q.eq("job_id", jobId).orderByDesc("id");
        Page<TrainingJobStateEventPO> result = mapper.selectPage(new Page<>(page, size), q);
        List<TrainingJobStateEvent> records = new ArrayList<>(result.getRecords().stream()
                .map(this::toView).toList());
        java.util.Collections.reverse(records);
        return PageResult.of(result.getCurrent(), result.getSize(), result.getTotal(), records);
    }

    private TrainingJobStateEvent toView(TrainingJobStateEventPO po) {
        return new TrainingJobStateEvent(po.getId(), po.getJobId(), po.getFromState(), po.getToState(),
                po.getReason(), po.getActor(), po.getAttempt(), po.getCreatedAt());
    }

    @Override
    public List<TrainingJobStateEvent> listByJob(Long jobId, int limit) {
        QueryWrapper<TrainingJobStateEventPO> q = new QueryWrapper<>();
        q.eq("job_id", jobId).orderByAsc("id").last("limit " + Math.max(1, Math.min(limit, 500)));
        List<TrainingJobStateEvent> list = new ArrayList<>();
        for (TrainingJobStateEventPO po : mapper.selectList(q)) {
            list.add(toView(po));
        }
        return list;
    }
}
