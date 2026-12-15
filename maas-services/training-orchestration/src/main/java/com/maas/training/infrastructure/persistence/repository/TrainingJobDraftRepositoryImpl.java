/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.training.infrastructure.persistence.repository;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.maas.training.domain.repository.TrainingJobDraftRepository;
import com.maas.training.infrastructure.persistence.mapper.TrainingJobDraftMapper;
import com.maas.training.infrastructure.persistence.po.TrainingJobDraftPO;
import org.springframework.stereotype.Repository;

import java.time.OffsetDateTime;
import java.util.Optional;

/**
 * 训练草稿仓储实现（MyBatis-Plus）。
 *
 * <p>分层：infrastructure。</p>
 */
@Repository
public class TrainingJobDraftRepositoryImpl implements TrainingJobDraftRepository {

    private final TrainingJobDraftMapper mapper;

    public TrainingJobDraftRepositoryImpl(TrainingJobDraftMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public Optional<Draft> findByOwner(String ownerId) {
        TrainingJobDraftPO po = mapper.selectOne(new LambdaQueryWrapper<TrainingJobDraftPO>()
                .eq(TrainingJobDraftPO::getOwnerId, ownerId)
                .orderByDesc(TrainingJobDraftPO::getUpdatedAt)
                .last("LIMIT 1"));
        return po == null ? Optional.empty() : Optional.of(new Draft(po.getPayloadJson(), po.getUpdatedAt()));
    }

    @Override
    public void save(String ownerId, String payload) {
        TrainingJobDraftPO existing = mapper.selectOne(new LambdaQueryWrapper<TrainingJobDraftPO>()
                .eq(TrainingJobDraftPO::getOwnerId, ownerId)
                .last("LIMIT 1"));
        if (existing == null) {
            TrainingJobDraftPO po = new TrainingJobDraftPO();
            po.setOwnerId(ownerId);
            po.setPayloadJson(payload);
            po.setCreatedAt(OffsetDateTime.now());
            po.setUpdatedAt(OffsetDateTime.now());
            mapper.insert(po);
        } else {
            existing.setPayloadJson(payload);
            existing.setUpdatedAt(OffsetDateTime.now());
            mapper.updateById(existing);
        }
    }

    @Override
    public void deleteByOwner(String ownerId) {
        mapper.delete(new LambdaQueryWrapper<TrainingJobDraftPO>()
                .eq(TrainingJobDraftPO::getOwnerId, ownerId));
    }
}
