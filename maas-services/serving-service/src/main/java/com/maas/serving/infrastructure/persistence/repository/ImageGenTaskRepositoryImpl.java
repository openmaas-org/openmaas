/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.serving.infrastructure.persistence.repository;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.maas.common.core.result.PageResult;
import com.maas.serving.domain.entity.ImageGenTask;
import com.maas.serving.domain.repository.ImageGenTaskRepository;
import com.maas.serving.domain.vo.ImageGenStatus;
import com.maas.serving.domain.vo.ImageGenTaskScope;
import com.maas.serving.infrastructure.persistence.converter.ImageGenTaskConverter;
import com.maas.serving.infrastructure.persistence.mapper.ImageGenTaskMapper;
import com.maas.serving.infrastructure.persistence.po.ImageGenTaskPO;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;

/**
 * 图像生成任务仓储实现。
 *
 * <p>分层：infrastructure。leaseNext 在数据库事务内使用 SKIP LOCKED。</p>
 */
@Repository
public class ImageGenTaskRepositoryImpl implements ImageGenTaskRepository {

    private final ImageGenTaskMapper mapper;

    public ImageGenTaskRepositoryImpl(ImageGenTaskMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public ImageGenTask save(ImageGenTask task) {
        ImageGenTaskPO po = ImageGenTaskConverter.toPO(task);
        mapper.insert(po);
        return ImageGenTaskConverter.toDomain(po);
    }

    @Override
    public void update(ImageGenTask task) {
        mapper.updateById(ImageGenTaskConverter.toPO(task));
        // MyBatis-Plus updateById 默认忽略 null；隐藏/恢复/重试血缘需显式写回 null。
        mapper.update(null, new LambdaUpdateWrapper<ImageGenTaskPO>()
                .eq(ImageGenTaskPO::getId, task.getId())
                .set(ImageGenTaskPO::getHiddenAt, task.getHiddenAt())
                .set(ImageGenTaskPO::getHiddenBy, task.getHiddenBy())
                .set(ImageGenTaskPO::getRetryOfTaskId, task.getRetryOfTaskId()));
    }

    @Override
    public void deleteById(Long id) {
        mapper.deleteById(id);
    }

    @Override
    public void updateProgress(ImageGenTask task) {
        mapper.update(null, new LambdaUpdateWrapper<ImageGenTaskPO>()
                .eq(ImageGenTaskPO::getId, task.getId())
                .set(ImageGenTaskPO::getStatus,
                        task.getStatus() == null ? null : task.getStatus().wire())
                .set(ImageGenTaskPO::getLeaseUntil, task.getLeaseUntil())
                .set(ImageGenTaskPO::getWorkerId, task.getWorkerId())
                .set(ImageGenTaskPO::getProgress, task.getProgress())
                .set(ImageGenTaskPO::getPhase, task.getPhase())
                .set(ImageGenTaskPO::getCurrentStep, task.getCurrentStep())
                .set(ImageGenTaskPO::getTotalSteps, task.getTotalSteps())
                .set(ImageGenTaskPO::getEtaSeconds, task.getEtaSeconds())
                .set(ImageGenTaskPO::getUpdatedAt, task.getUpdatedAt()));
    }

    @Override
    public void updateSnapshot(ImageGenTask task) {
        mapper.update(null, new LambdaUpdateWrapper<ImageGenTaskPO>()
                .eq(ImageGenTaskPO::getId, task.getId())
                .set(ImageGenTaskPO::getSnapshotCount, task.getSnapshotCount())
                .set(ImageGenTaskPO::getLatestSnapshotId, task.getLatestSnapshotId())
                .set(ImageGenTaskPO::getLatestSnapshotStep, task.getLatestSnapshotStep())
                .set(ImageGenTaskPO::getLatestSnapshotKey, task.getLatestSnapshotKey())
                .set(ImageGenTaskPO::getUpdatedAt, task.getUpdatedAt()));
    }

    @Override
    public Optional<ImageGenTask> findById(Long id) {
        return Optional.ofNullable(ImageGenTaskConverter.toDomain(mapper.selectById(id)));
    }

    @Override
    public PageResult<ImageGenTask> page(ImageGenStatus status, ImageGenTaskScope scope,
                                         long page, long size) {
        ImageGenTaskScope effectiveScope = scope == null ? ImageGenTaskScope.RECENT : scope;
        LambdaQueryWrapper<ImageGenTaskPO> wrapper = new LambdaQueryWrapper<ImageGenTaskPO>()
                .eq(status != null, ImageGenTaskPO::getStatus, status == null ? null : status.wire());
        if (effectiveScope == ImageGenTaskScope.HIDDEN) {
            wrapper.isNotNull(ImageGenTaskPO::getHiddenAt);
        } else {
            wrapper.isNull(ImageGenTaskPO::getHiddenAt);
        }
        if (effectiveScope == ImageGenTaskScope.FAVORITE) {
            wrapper.eq(ImageGenTaskPO::getFavorite, true);
        }
        if (effectiveScope == ImageGenTaskScope.ACTIVE) {
            wrapper.in(ImageGenTaskPO::getStatus, activeStatuses());
        } else if (effectiveScope == ImageGenTaskScope.RECENT) {
            OffsetDateTime cutoff = OffsetDateTime.now()
                    .minusDays(ImageGenTaskScope.RECENT_DAYS);
            wrapper.and(query -> query.in(ImageGenTaskPO::getStatus, activeStatuses())
                    .or()
                    .ge(ImageGenTaskPO::getFinishedAt, cutoff));
        }
        wrapper.orderByDesc(ImageGenTaskPO::getCreatedAt);
        Page<ImageGenTaskPO> result = mapper.selectPage(
                new Page<>(Math.max(1, page), Math.min(100, Math.max(1, size))), wrapper);
        List<ImageGenTask> records = result.getRecords().stream()
                .map(ImageGenTaskConverter::toDomain).toList();
        return PageResult.of(result.getCurrent(), result.getSize(), result.getTotal(), records);
    }

    /** 非终态状态集合。 */
    private List<String> activeStatuses() {
        return List.of(
                ImageGenStatus.QUEUED.wire(),
                ImageGenStatus.LEASED.wire(),
                ImageGenStatus.LOADING.wire(),
                ImageGenStatus.RUNNING.wire(),
                ImageGenStatus.POSTPROCESSING.wire());
    }

    @Override
    public Optional<ImageGenTask> findByIdempotencyKey(Long tenantId, String key) {
        ImageGenTaskPO po = mapper.selectOne(new LambdaQueryWrapper<ImageGenTaskPO>()
                .eq(ImageGenTaskPO::getTenantId, tenantId)
                .eq(ImageGenTaskPO::getIdempotencyKey, key)
                .last("limit 1"));
        return Optional.ofNullable(ImageGenTaskConverter.toDomain(po));
    }

    @Override
    @Transactional
    public Optional<ImageGenTask> leaseNext(Long tenantId, String workerId, int leaseSeconds) {
        ImageGenTaskPO po = mapper.selectNextQueuedForUpdate(tenantId);
        if (po == null) {
            return Optional.empty();
        }
        ImageGenTask task = ImageGenTaskConverter.toDomain(po);
        task.lease(workerId, OffsetDateTime.now().plusSeconds(Math.max(1, leaseSeconds)));
        mapper.updateById(ImageGenTaskConverter.toPO(task));
        return Optional.of(task);
    }

    @Override
    public List<ImageGenTask> findQueued(int limit) {
        return mapper.selectQueued(Math.max(1, limit)).stream()
                .map(ImageGenTaskConverter::toDomain)
                .toList();
    }

    @Override
    public Optional<ImageGenTask> findByIdAny(Long id) {
        return Optional.ofNullable(ImageGenTaskConverter.toDomain(mapper.selectByIdAny(id)));
    }

    @Override
    public List<ImageGenTask> findActiveByWorker(String workerId) {
        if (workerId == null || workerId.isBlank()) {
            return List.of();
        }
        return mapper.selectActiveByWorker(workerId).stream()
                .map(ImageGenTaskConverter::toDomain)
                .toList();
    }

    @Override
    @Transactional
    public Optional<ImageGenTask> leaseTask(Long id, String workerId, int leaseSeconds) {
        return leaseTask(id, workerId, null, null, leaseSeconds);
    }

    @Override
    @Transactional
    public Optional<ImageGenTask> leaseTask(Long id, String workerId, String workerBootId,
                                            String leaseToken, int leaseSeconds) {
        int changed = mapper.leaseById(id, workerId,
                OffsetDateTime.now().plusSeconds(Math.max(1, leaseSeconds)),
                workerBootId, leaseToken);
        if (changed == 0) {
            return Optional.empty();
        }
        return findByIdAny(id);
    }

    @Override
    public boolean requeueLease(Long id, String workerId) {
        return mapper.requeueLease(id, workerId) > 0;
    }

    @Override
    public boolean requeueAfterWorkerRestart(Long id, String workerId, int recoveryPriority) {
        return mapper.requeueAfterWorkerRestart(id, workerId, recoveryPriority) > 0;
    }

    @Override
    public boolean failQueued(Long id, String code, String message) {
        return mapper.failQueued(id, code, message) > 0;
    }

    @Override
    public List<ImageGenTask> findExpiredLeases(OffsetDateTime now, int limit) {
        return mapper.selectExpiredLeases(now, Math.max(1, limit)).stream()
                .map(ImageGenTaskConverter::toDomain)
                .toList();
    }

    @Override
    public long countByStatus(ImageGenStatus status) {
        Long count = mapper.selectCount(new LambdaQueryWrapper<ImageGenTaskPO>()
                .eq(ImageGenTaskPO::getStatus, status.wire()));
        return count == null ? 0 : count;
    }

    @Override
    public Optional<OffsetDateTime> oldestQueuedAt(Long tenantId) {
        return Optional.ofNullable(mapper.selectOldestQueuedAt(tenantId));
    }

    @Override
    public boolean renewLease(Long id, String workerId, OffsetDateTime leaseUntil,
                              OffsetDateTime now) {
        return mapper.renewLease(id, workerId, leaseUntil, now) > 0;
    }

    @Override
    public boolean requeueExpired(Long id, OffsetDateTime now) {
        return mapper.requeueExpired(id, now) > 0;
    }

    @Override
    public boolean failExpired(Long id, OffsetDateTime now, String code, String message) {
        return mapper.failExpired(id, now, code, message) > 0;
    }

    @Override
    public List<ImageGenTask> findTimedOutQueued(OffsetDateTime deadline, int limit) {
        return mapper.selectTimedOutQueued(deadline, Math.max(1, limit)).stream()
                .map(ImageGenTaskConverter::toDomain)
                .toList();
    }

    @Override
    public boolean failQueueTimeout(Long id) {
        return mapper.failQueueTimeout(id) > 0;
    }
}
