/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.pipeline.infrastructure.persistence.repository;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.maas.common.core.result.PageResult;
import com.maas.common.core.tenant.TenantContext;
import com.maas.common.mybatis.SearchText;
import com.maas.pipeline.domain.entity.PipelineRun;
import com.maas.pipeline.domain.repository.PipelineRunRepository;
import com.maas.pipeline.domain.vo.PipelineRunQuery;
import com.maas.pipeline.infrastructure.persistence.converter.PipelineRunConverter;
import com.maas.pipeline.infrastructure.persistence.mapper.PipelineRunMapper;
import com.maas.pipeline.infrastructure.persistence.po.PipelineRunPO;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.Optional;

/**
 * 流水线运行仓储实现。
 *
 * <p>分层：infrastructure。</p>
 */
@Repository
public class PipelineRunRepositoryImpl implements PipelineRunRepository {

    private final PipelineRunMapper mapper;

    public PipelineRunRepositoryImpl(PipelineRunMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public PipelineRun save(PipelineRun run) {
        PipelineRunPO po = PipelineRunConverter.toPO(run);
        if (po.getCreatedAt() == null) {
            po.setCreatedAt(OffsetDateTime.now());
        }
        mapper.insert(po);
        return PipelineRunConverter.toDomain(po);
    }

    @Override
    public void update(PipelineRun run) {
        PipelineRunPO po = PipelineRunConverter.toPO(run);
        // 心跳/领取使用独立 UPDATE，不递增版本；更新前读取最新版本，避免乐观锁误判。
        PipelineRunPO latest = mapper.selectById(run.getId());
        if (latest != null) {
            po.setVersion(latest.getVersion());
            // 取消请求是并发写：执行器回写状态时不得覆盖。
            po.setCancelRequested(Boolean.TRUE.equals(latest.getCancelRequested()) || run.isCancelRequested());
        }
        mapper.updateById(po);
    }

    @Override
    public Optional<PipelineRun> findByRunId(String runId) {
        return mapper.selectList(new LambdaQueryWrapper<PipelineRunPO>()
                        .eq(PipelineRunPO::getRunId, runId)
                        .last("limit 1"))
                .stream().findFirst().map(PipelineRunConverter::toDomain);
    }

    @Override
    @Transactional
    public Optional<PipelineRun> claimNext(String leaseOwner, OffsetDateTime leaseUntil) {
        PipelineRunPO po = mapper.claimNext(TenantContext.getTenantId());
        if (po == null) {
            return Optional.empty();
        }
        po.setStatus("RUNNING");
        po.setLeaseOwner(leaseOwner);
        po.setLeaseUntil(leaseUntil);
        po.setHeartbeatAt(OffsetDateTime.now());
        po.setLeaseAttempt(po.getLeaseAttempt() == null ? 1 : po.getLeaseAttempt() + 1);
        if (po.getStartedAt() == null) {
            po.setStartedAt(OffsetDateTime.now());
        }
        mapper.updateById(po);
        return Optional.of(PipelineRunConverter.toDomain(po));
    }

    @Override
    public boolean renewLease(Long id, String leaseOwner, OffsetDateTime leaseUntil) {
        int rows = mapper.update(null, new LambdaUpdateWrapper<PipelineRunPO>()
                .eq(PipelineRunPO::getId, id)
                .eq(PipelineRunPO::getStatus, "RUNNING")
                .eq(PipelineRunPO::getLeaseOwner, leaseOwner)
                .set(PipelineRunPO::getLeaseUntil, leaseUntil)
                .set(PipelineRunPO::getHeartbeatAt, OffsetDateTime.now()));
        return rows > 0;
    }

    @Override
    @Transactional
    public Optional<PipelineRun> claimExpired(String leaseOwner, OffsetDateTime leaseUntil) {
        PipelineRunPO po = mapper.claimExpired(TenantContext.getTenantId());
        if (po == null) {
            return Optional.empty();
        }
        po.setLeaseOwner(leaseOwner);
        po.setLeaseUntil(leaseUntil);
        po.setHeartbeatAt(OffsetDateTime.now());
        po.setLeaseAttempt(po.getLeaseAttempt() == null ? 1 : po.getLeaseAttempt() + 1);
        mapper.updateById(po);
        return Optional.of(PipelineRunConverter.toDomain(po));
    }

    @Override
    public int failExpiredLeases() {
        return mapper.failExpiredLeases(TenantContext.getTenantId());
    }

    @Override
    public java.util.List<PipelineRun> findRunningCancelRequested() {
        return mapper.selectList(new LambdaQueryWrapper<PipelineRunPO>()
                        .eq(PipelineRunPO::getStatus, "RUNNING")
                        .eq(PipelineRunPO::getCancelRequested, true))
                .stream().map(PipelineRunConverter::toDomain).toList();
    }

    @Override
    public java.util.List<PipelineRun> findPendingApprovalBefore(java.time.OffsetDateTime cutoff, int limit) {
        return mapper.selectList(new LambdaQueryWrapper<PipelineRunPO>()
                        .eq(PipelineRunPO::getApprovalStatus, "PENDING")
                        .eq(PipelineRunPO::isApprovalTimeoutNotified, false)
                        .lt(PipelineRunPO::getCreatedAt, cutoff)
                        .orderByAsc(PipelineRunPO::getCreatedAt)
                        .last("limit " + Math.max(1, Math.min(200, limit))))
                .stream().map(PipelineRunConverter::toDomain).toList();
    }

    @Override
    public PageResult<PipelineRun> page(PipelineRunQuery query, long page, long size) {
        LambdaQueryWrapper<PipelineRunPO> wrapper = new LambdaQueryWrapper<>();
        String keyword = SearchText.contains(query.keyword());
        if (keyword != null) {
            wrapper.and(w -> w.apply("name ILIKE {0}", keyword).or().apply("run_id ILIKE {0}", keyword));
        }
        wrapper.eq(query.status() != null, PipelineRunPO::getStatus,
                        query.status() == null ? null : query.status().wire())
                .eq(query.pathType() != null, PipelineRunPO::getPathType,
                        query.pathType() == null ? null : query.pathType().wire())
                .ge(query.createdFrom() != null, PipelineRunPO::getCreatedAt, query.createdFrom())
                .le(query.createdTo() != null, PipelineRunPO::getCreatedAt, query.createdTo())
                .eq(query.createdBy() != null, PipelineRunPO::getCreatedBy, query.createdBy())
                .orderByDesc(PipelineRunPO::getCreatedAt);
        Page<PipelineRunPO> result = mapper.selectPage(new Page<>(page, size), wrapper);
        return PageResult.of(result.getCurrent(), result.getSize(), result.getTotal(),
                result.getRecords().stream().map(PipelineRunConverter::toDomain).toList());
    }
}
