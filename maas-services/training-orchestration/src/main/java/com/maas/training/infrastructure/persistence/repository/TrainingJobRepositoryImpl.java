/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.training.infrastructure.persistence.repository;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.maas.common.core.result.PageResult;
import com.maas.common.mybatis.SearchText;
import com.maas.training.domain.entity.TrainingJob;
import com.maas.training.domain.repository.TrainingJobRepository;
import com.maas.training.domain.vo.TrainingJobQuery;
import com.maas.training.infrastructure.persistence.converter.TrainingJobConverter;
import com.maas.training.infrastructure.persistence.mapper.TrainingJobMapper;
import com.maas.training.infrastructure.persistence.po.TrainingJobPO;
import com.maas.training.app.support.JobTransitionContext;
import com.maas.training.domain.statemachine.TrainingJobStateMachine;
import com.maas.training.domain.vo.JobStatus;
import org.springframework.stereotype.Repository;

import java.util.Objects;

import java.util.List;
import java.util.Optional;

/**
 * 训练任务仓储实现。
 *
 * <p>分层：infrastructure。租户过滤与逻辑删除由 MyBatis-Plus 拦截器自动完成。</p>
 */
@Repository
public class TrainingJobRepositoryImpl implements TrainingJobRepository {

    private final TrainingJobMapper mapper;
    private final TrainingJobStateEventStore stateEventStore;

    public TrainingJobRepositoryImpl(TrainingJobMapper mapper, TrainingJobStateEventStore stateEventStore) {
        this.mapper = mapper;
        this.stateEventStore = stateEventStore;
    }

    @Override
    public Optional<TrainingJob> findById(Long id) {
        return Optional.ofNullable(TrainingJobConverter.toDomain(mapper.selectById(id)));
    }

    @Override
    public TrainingJob save(TrainingJob job) {
        TrainingJobPO po = TrainingJobConverter.toPO(job);
        mapper.insert(po);
        return TrainingJobConverter.toDomain(po);
    }

    @Override
    public void update(TrainingJob job) {
        TrainingJobPO existing = mapper.selectById(job.getId());
        TrainingJobPO po = TrainingJobConverter.toPO(job);
        mapper.updateById(po);
        recordTransition(existing, po);   // P5：状态事件审计
    }

    /** 状态变化时写审计事件（幂等键去重）。 */
    private void recordTransition(TrainingJobPO existing, TrainingJobPO updated) {
        if (existing == null || Objects.equals(existing.getStatus(), updated.getStatus())) {
            return;
        }
        try {
            JobStatus from = existing.getStatus() == null ? null : JobStatus.fromWire(existing.getStatus());
            JobStatus to = JobStatus.fromWire(updated.getStatus());
            String reason = TrainingJobStateMachine.reasonFor(from, to, updated.getErrorMessage());
            stateEventStore.append(updated.getId(), existing.getTenantId(), existing.getStatus(),
                    updated.getStatus(), reason, JobTransitionContext.actor(), updated.getRetryCount());
        } catch (Exception ex) {  // noqa: BLE001 - 审计失败不阻断主流程
            org.slf4j.LoggerFactory.getLogger(TrainingJobRepositoryImpl.class)
                    .warn("[JOB STATE EVENT] record failed job={}: {}", updated.getId(), ex.getMessage());
        }
    }

    @Override
    public PageResult<TrainingJob> page(TrainingJobQuery query, long page, long size) {
        LambdaQueryWrapper<TrainingJobPO> wrapper = new LambdaQueryWrapper<>();
        String kw = SearchText.contains(query.keyword());
        wrapper.apply(kw != null, "name ILIKE {0}", kw)
                .eq(query.method() != null, TrainingJobPO::getMethod,
                        query.method() == null ? null : query.method().wire())
                .eq(query.status() != null, TrainingJobPO::getStatus,
                        query.status() == null ? null : query.status().wire())
                .orderByDesc(TrainingJobPO::getCreatedAt);
        Page<TrainingJobPO> result = mapper.selectPage(new Page<>(page, size), wrapper);
        List<TrainingJob> records = result.getRecords().stream()
                .map(TrainingJobConverter::toDomain)
                .toList();
        return PageResult.of(result.getCurrent(), result.getSize(), result.getTotal(), records);
    }

    @Override
    public List<TrainingJob> findByStatus(com.maas.training.domain.vo.JobStatus status) {
        LambdaQueryWrapper<TrainingJobPO> wrapper = new LambdaQueryWrapper<TrainingJobPO>()
                .eq(TrainingJobPO::getStatus, status.wire())
                .orderByDesc(TrainingJobPO::getPriority)   // G1：优先级高的先调度
                .orderByAsc(TrainingJobPO::getCreatedAt);  // 同级按提交先后
        return mapper.selectList(wrapper).stream()
                .map(TrainingJobConverter::toDomain)
                .toList();
    }

    @Override
    public Optional<TrainingJob> findByName(String name) {
        if (name == null || name.isBlank()) {
            return Optional.empty();
        }
        return mapper.selectList(new LambdaQueryWrapper<TrainingJobPO>()
                        .eq(TrainingJobPO::getName, name.trim())
                        .orderByDesc(TrainingJobPO::getId)
                        .last("limit 1"))
                .stream().findFirst().map(TrainingJobConverter::toDomain);
    }

    @Override
    public List<Long> listActiveIds() {
        LambdaQueryWrapper<TrainingJobPO> wrapper = new LambdaQueryWrapper<TrainingJobPO>()
                .in(TrainingJobPO::getStatus, "running", "paused", "cancelling");
        return mapper.selectList(wrapper).stream().map(TrainingJobPO::getId).toList();
    }
}
