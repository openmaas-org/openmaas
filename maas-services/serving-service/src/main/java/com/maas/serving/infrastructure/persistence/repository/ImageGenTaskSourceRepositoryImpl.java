/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.serving.infrastructure.persistence.repository;

import com.maas.serving.domain.entity.ImageGenTaskSource;
import com.maas.serving.domain.repository.ImageGenTaskSourceRepository;
import com.maas.serving.infrastructure.persistence.converter.ImageGenTaskSourceConverter;
import com.maas.serving.infrastructure.persistence.mapper.ImageGenTaskSourceMapper;
import com.maas.serving.infrastructure.persistence.po.ImageGenTaskSourcePO;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

/** 图像生成任务来源仓储实现。 */
@Repository
public class ImageGenTaskSourceRepositoryImpl implements ImageGenTaskSourceRepository {

    private final ImageGenTaskSourceMapper mapper;

    public ImageGenTaskSourceRepositoryImpl(ImageGenTaskSourceMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public Optional<ImageGenTaskSource> findById(Long taskId) {
        return Optional.ofNullable(ImageGenTaskSourceConverter.toDomain(mapper.selectById(taskId)));
    }

    @Override
    public List<ImageGenTaskSource> findByIds(Collection<Long> taskIds) {
        if (taskIds == null || taskIds.isEmpty()) {
            return List.of();
        }
        return mapper.selectBatchIds(taskIds).stream()
                .map(ImageGenTaskSourceConverter::toDomain).toList();
    }

    @Override
    public ImageGenTaskSource save(ImageGenTaskSource source) {
        ImageGenTaskSourcePO po = ImageGenTaskSourceConverter.toPO(source);
        mapper.insert(po);
        return ImageGenTaskSourceConverter.toDomain(po);
    }

    @Override
    public void update(ImageGenTaskSource source) {
        mapper.updateById(ImageGenTaskSourceConverter.toPO(source));
    }

    @Override
    public void deleteById(Long taskId) {
        mapper.deleteById(taskId);
    }
}
