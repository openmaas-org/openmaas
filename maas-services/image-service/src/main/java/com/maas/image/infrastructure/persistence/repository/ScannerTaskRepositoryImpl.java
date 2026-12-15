/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.image.infrastructure.persistence.repository;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import com.maas.image.domain.repository.ScannerTaskRepository;
import com.maas.image.domain.vo.ScannerTask;
import com.maas.image.infrastructure.persistence.mapper.ScannerTaskMapper;
import com.maas.image.infrastructure.persistence.po.ScannerTaskPO;
import org.springframework.stereotype.Repository;

import java.time.OffsetDateTime;
import java.util.Optional;

/** 镜像内容扫描任务仓储实现。 */
@Repository
public class ScannerTaskRepositoryImpl implements ScannerTaskRepository {

    private final ScannerTaskMapper mapper;

    public ScannerTaskRepositoryImpl(ScannerTaskMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public void save(ScannerTask task) {
        ScannerTaskPO po = new ScannerTaskPO();
        po.setTenantId(task.tenantId());
        po.setSubjectType(task.subjectType());
        po.setSubjectId(task.subjectId());
        po.setRepository(task.repository());
        po.setReference(task.reference());
        po.setScanType(task.scanType());
        po.setStatus(task.status());
        po.setCreatedAt(OffsetDateTime.now());
        mapper.insert(po);
    }

    @Override
    public Optional<ScannerTask> findById(Long id) {
        return Optional.ofNullable(mapper.selectById(id)).map(this::toView);
    }

    @Override
    public Optional<ScannerTask> nextPending() {
        QueryWrapper<ScannerTaskPO> q = new QueryWrapper<>();
        q.eq("status", "pending").orderByAsc("id").last("limit 1");
        return mapper.selectList(q).stream().findFirst().map(this::toView);
    }

    @Override
    public void markRunning(Long id, String nodeId) {
        mapper.update(null, new UpdateWrapper<ScannerTaskPO>().eq("id", id)
                .set("status", "running").set("node_id", nodeId).set("started_at", OffsetDateTime.now()));
    }

    @Override
    public java.util.List<ScannerTask> listBySubject(String subjectType, Long subjectId) {
        QueryWrapper<ScannerTaskPO> q = new QueryWrapper<>();
        q.eq("subject_type", subjectType).eq("subject_id", subjectId).orderByAsc("id");
        return mapper.selectList(q).stream().map(this::toView).toList();
    }

    @Override
    public Optional<ScannerTask> findLatestBySubject(String subjectType, Long subjectId) {
        QueryWrapper<ScannerTaskPO> q = new QueryWrapper<>();
        q.eq("subject_type", subjectType).eq("subject_id", subjectId).orderByDesc("id").last("limit 1");
        return mapper.selectList(q).stream().findFirst().map(this::toView);
    }

    @Override
    public Optional<ScannerTask> findLatestBySubjectAndType(String subjectType, Long subjectId, String scanType) {
        QueryWrapper<ScannerTaskPO> q = new QueryWrapper<>();
        q.eq("subject_type", subjectType).eq("subject_id", subjectId).eq("scan_type", scanType)
                .orderByDesc("id").last("limit 1");
        return mapper.selectList(q).stream().findFirst().map(this::toView);
    }

    @Override
    public boolean existsActive(String subjectType, Long subjectId, String scanType) {
        QueryWrapper<ScannerTaskPO> q = new QueryWrapper<>();
        q.eq("subject_type", subjectType).eq("subject_id", subjectId).eq("scan_type", scanType)
                .in("status", "pending", "running");
        Long n = mapper.selectCount(q);
        return n != null && n > 0;
    }

    @Override
    public Optional<ScannerTask> findActiveBySubject(String subjectType, Long subjectId) {
        QueryWrapper<ScannerTaskPO> q = new QueryWrapper<>();
        q.eq("subject_type", subjectType).eq("subject_id", subjectId).in("status", "pending", "running")
                .orderByAsc("id").last("limit 1");
        return mapper.selectList(q).stream().findFirst().map(this::toView);
    }

    @Override
    public void updateStatus(Long id, String status, String errorMessage) {
        mapper.update(null, new UpdateWrapper<ScannerTaskPO>().eq("id", id)
                .set("status", status).set("error_message", errorMessage)
                .set("finished_at", OffsetDateTime.now()));
    }

    @Override
    public void resetPending(Long id) {
        mapper.update(null, new UpdateWrapper<ScannerTaskPO>().eq("id", id)
                .set("status", "pending").set("node_id", null).set("started_at", null)
                .set("finished_at", null).set("error_message", null));
    }

    @Override
    public int failStale(OffsetDateTime deadline) {
        return mapper.update(null, new UpdateWrapper<ScannerTaskPO>()
                .eq("status", "running").lt("started_at", deadline)
                .set("status", "failed").set("error_message", "扫描超时（僵尸任务回收）")
                .set("finished_at", OffsetDateTime.now()));
    }

    @Override
    public java.util.List<ScannerTask> listByStatus(String status, int limit) {
        QueryWrapper<ScannerTaskPO> q = new QueryWrapper<>();
        if (status != null && !status.isBlank()) {
            q.eq("status", status);
        }
        q.orderByAsc("id").last("limit " + Math.max(1, limit));
        return mapper.selectList(q).stream().map(this::toView).toList();
    }

    @Override
    public void markFinished(Long id, String status, String errorMessage) {
        mapper.update(null, new UpdateWrapper<ScannerTaskPO>().eq("id", id)
                .set("status", status).set("error_message", errorMessage)
                .set("finished_at", OffsetDateTime.now()));
    }

    private ScannerTask toView(ScannerTaskPO po) {
        return new ScannerTask(po.getId(), po.getTenantId(), po.getSubjectType(), po.getSubjectId(),
                po.getRepository(), po.getReference(), po.getScanType(), po.getStatus(), po.getNodeId(),
                po.getErrorMessage(),
                po.getCreatedAt(), po.getStartedAt(), po.getFinishedAt());
    }
}
