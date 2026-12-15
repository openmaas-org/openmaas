/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.serving.infrastructure.persistence.repository;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.IdWorker;
import com.maas.serving.domain.entity.ImageGenTaskSnapshot;
import com.maas.serving.domain.repository.ImageGenTaskSnapshotRepository;
import com.maas.serving.infrastructure.persistence.converter.ImageGenTaskSnapshotConverter;
import com.maas.serving.infrastructure.persistence.mapper.ImageGenTaskSnapshotMapper;
import com.maas.serving.infrastructure.persistence.po.ImageGenTaskSnapshotPO;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

/**
 * 图像生成过程快照仓储实现。
 *
 * <p>分层：infrastructure。</p>
 */
@Repository
public class ImageGenTaskSnapshotRepositoryImpl implements ImageGenTaskSnapshotRepository {

    private final ImageGenTaskSnapshotMapper mapper;

    public ImageGenTaskSnapshotRepositoryImpl(ImageGenTaskSnapshotMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public ImageGenTaskSnapshot saveIfAbsent(ImageGenTaskSnapshot snapshot) {
        ImageGenTaskSnapshotPO po = ImageGenTaskSnapshotConverter.toPO(snapshot);
        if (po.getId() == null) {
            po.setId(IdWorker.getId());
        }
        mapper.insertIgnore(po.getId(), po.getTenantId(), po.getTaskId(), po.getStep(),
                po.getTotalSteps(), po.getBucket(), po.getObjectKey(), po.getChecksum(),
                po.getSizeBytes(), po.getTriggerType(), po.getCreatedAt());
        return findByTaskId(snapshot.getTaskId()).stream()
                .filter(item -> item.getStep() == snapshot.getStep())
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("快照写入后不可读"));
    }

    @Override
    public List<ImageGenTaskSnapshot> findByTaskId(Long taskId) {
        return mapper.selectList(new LambdaQueryWrapper<ImageGenTaskSnapshotPO>()
                        .eq(ImageGenTaskSnapshotPO::getTaskId, taskId)
                        .orderByAsc(ImageGenTaskSnapshotPO::getStep))
                .stream().map(ImageGenTaskSnapshotConverter::toDomain).toList();
    }

    @Override
    public void deleteByTaskId(Long taskId) {
        mapper.delete(new LambdaQueryWrapper<ImageGenTaskSnapshotPO>()
                .eq(ImageGenTaskSnapshotPO::getTaskId, taskId));
    }

    @Override
    public Optional<ImageGenTaskSnapshot> findById(Long taskId, Long snapshotId) {
        ImageGenTaskSnapshotPO po = mapper.selectOne(
                new LambdaQueryWrapper<ImageGenTaskSnapshotPO>()
                        .eq(ImageGenTaskSnapshotPO::getTaskId, taskId)
                        .eq(ImageGenTaskSnapshotPO::getId, snapshotId)
                        .last("limit 1"));
        return Optional.ofNullable(ImageGenTaskSnapshotConverter.toDomain(po));
    }
}
