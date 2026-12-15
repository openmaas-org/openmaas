/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.serving.infrastructure.persistence.repository;

import com.maas.serving.domain.entity.ImageGenTaskCondition;
import com.maas.serving.domain.repository.ImageGenTaskConditionRepository;
import com.maas.serving.infrastructure.persistence.converter.ImageGenTaskConditionConverter;
import com.maas.serving.infrastructure.persistence.mapper.ImageGenTaskConditionMapper;
import com.maas.serving.infrastructure.persistence.po.ImageGenTaskConditionPO;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

/** 条件图仓储实现。 */
@Repository
public class ImageGenTaskConditionRepositoryImpl implements ImageGenTaskConditionRepository {

    private final ImageGenTaskConditionMapper mapper;

    public ImageGenTaskConditionRepositoryImpl(ImageGenTaskConditionMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public Optional<ImageGenTaskCondition> findById(Long taskId) {
        return Optional.ofNullable(ImageGenTaskConditionConverter.toDomain(
                mapper.selectOne(new LambdaQueryWrapper<ImageGenTaskConditionPO>()
                        .eq(ImageGenTaskConditionPO::getTaskId, taskId).last("limit 1"))));
    }

    @Override
    public List<ImageGenTaskCondition> findByIds(Collection<Long> taskIds) {
        if (taskIds == null || taskIds.isEmpty()) return List.of();
        return mapper.selectList(new LambdaQueryWrapper<ImageGenTaskConditionPO>()
                        .in(ImageGenTaskConditionPO::getTaskId, taskIds))
                .stream().map(ImageGenTaskConditionConverter::toDomain).toList();
    }

    @Override
    public ImageGenTaskCondition save(ImageGenTaskCondition condition) {
        ImageGenTaskConditionPO po = ImageGenTaskConditionConverter.toPO(condition);
        if (po.getId() == null) po.setId(com.baomidou.mybatisplus.core.toolkit.IdWorker.getId());
        mapper.insert(po);
        return ImageGenTaskConditionConverter.toDomain(po);
    }

    @Override
    public void deleteByTaskId(Long taskId) {
        mapper.delete(new LambdaQueryWrapper<ImageGenTaskConditionPO>()
                .eq(ImageGenTaskConditionPO::getTaskId, taskId));
    }
}
