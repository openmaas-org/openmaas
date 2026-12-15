/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.image.infrastructure.persistence.repository;

import com.baomidou.mybatisplus.core.toolkit.IdWorker;
import com.maas.image.domain.repository.ImageDependencyRepository;
import com.maas.image.infrastructure.persistence.mapper.ImageDependencyMapper;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Map;

/** 镜像依赖注册仓储实现。 */
@Repository
public class ImageDependencyRepositoryImpl implements ImageDependencyRepository {

    private final ImageDependencyMapper mapper;

    public ImageDependencyRepositoryImpl(ImageDependencyMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public void record(Long tenantId, Long artifactId, Long buildId, Long specId, String specJson,
                       String outputRepository, String outputTag, String baseRepository, String baseDigest) {
        mapper.insert(IdWorker.getId(), tenantId, artifactId, buildId, specId, specJson, outputRepository,
                outputTag, baseRepository, baseDigest);
    }

    @Override
    public List<Map<String, Object>> listByBaseRepository(String repository) {
        return mapper.listByBaseRepository(repository);
    }
}
