/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.pipeline.infrastructure.persistence.repository;

import com.maas.pipeline.domain.entity.PipelinePreflightSnapshot;
import com.maas.pipeline.domain.repository.PipelinePreflightRepository;
import com.maas.pipeline.domain.vo.PreflightStatus;
import com.maas.pipeline.infrastructure.persistence.mapper.PipelinePreflightMapper;
import com.maas.pipeline.infrastructure.persistence.po.PipelinePreflightSnapshotPO;
import org.springframework.stereotype.Repository;

import java.time.OffsetDateTime;
import java.util.Optional;

/**
 * 预检快照仓储实现。
 *
 * <p>分层：infrastructure。</p>
 */
@Repository
public class PipelinePreflightRepositoryImpl implements PipelinePreflightRepository {

    private final PipelinePreflightMapper mapper;

    public PipelinePreflightRepositoryImpl(PipelinePreflightMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public PipelinePreflightSnapshot save(PipelinePreflightSnapshot snapshot) {
        PipelinePreflightSnapshotPO po = new PipelinePreflightSnapshotPO();
        po.setTenantId(snapshot.getTenantId());
        po.setRunId(snapshot.getRunId());
        po.setStatus(snapshot.getStatus() == null ? null : snapshot.getStatus().wire());
        po.setPolicyVersion(snapshot.getPolicyVersion());
        po.setChecksJson(snapshot.getChecksJson());
        po.setConfirmedWarnings(snapshot.getConfirmedWarnings());
        po.setCheckedBy(snapshot.getCheckedBy());
        po.setCheckedAt(snapshot.getCheckedAt() == null ? OffsetDateTime.now() : snapshot.getCheckedAt());
        po.setCreatedAt(OffsetDateTime.now());
        mapper.insert(po);
        return toDomain(po);
    }

    @Override
    public Optional<PipelinePreflightSnapshot> findById(Long id) {
        return Optional.ofNullable(mapper.selectById(id)).map(this::toDomain);
    }

    private PipelinePreflightSnapshot toDomain(PipelinePreflightSnapshotPO po) {
        PipelinePreflightSnapshot target = new PipelinePreflightSnapshot();
        target.setId(po.getId());
        target.setTenantId(po.getTenantId());
        target.setRunId(po.getRunId());
        target.setStatus(po.getStatus() == null ? null : PreflightStatus.fromWire(po.getStatus()));
        target.setPolicyVersion(po.getPolicyVersion());
        target.setChecksJson(po.getChecksJson());
        target.setConfirmedWarnings(po.getConfirmedWarnings());
        target.setCheckedBy(po.getCheckedBy());
        target.setCheckedAt(po.getCheckedAt());
        target.setCreatedAt(po.getCreatedAt());
        return target;
    }
}
