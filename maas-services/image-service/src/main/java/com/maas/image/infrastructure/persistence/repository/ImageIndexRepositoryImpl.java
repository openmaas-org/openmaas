/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.image.infrastructure.persistence.repository;

import com.maas.image.domain.repository.ImageIndexRepository;
import com.maas.image.infrastructure.persistence.mapper.ImageIndexMapper;
import org.springframework.stereotype.Repository;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

/** 镜像产物索引仓储实现。 */
@Repository
public class ImageIndexRepositoryImpl implements ImageIndexRepository {

    private final ImageIndexMapper mapper;

    public ImageIndexRepositoryImpl(ImageIndexMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public Map<String, Object> artifactMeta(Long artifactId) {
        return mapper.artifactMeta(artifactId);
    }

    @Override
    public void upsert(Long artifactId, Long tenantId, String role, String vendor, String repository, String tag,
                       String digest, String platformsJson, Long sizeBytes, String manifestKey, String sbomKey,
                       String scanKey, String metaKey, String disposition, int critical, int high, int medium,
                       int low, OffsetDateTime builtAt) {
        mapper.upsert(com.baomidou.mybatisplus.core.toolkit.IdWorker.getId(), tenantId, artifactId, role, vendor,
                repository, tag, digest, platformsJson, sizeBytes, manifestKey, sbomKey, scanKey, metaKey,
                disposition, critical, high, medium, low, builtAt);
    }

    @Override
    public long count(String role, String tag, String disposition, String keyword) {
        return mapper.count(role, tag, disposition, keyword);
    }

    @Override
    public List<Map<String, Object>> list(String role, String tag, String disposition, String keyword,
                                          int limit, int offset) {
        return mapper.list(role, tag, disposition, keyword, limit, offset);
    }
}
