/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.image.infrastructure.persistence.repository;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.maas.image.domain.entity.ImageSpecHistory;
import com.maas.image.domain.repository.ImageSpecHistoryRepository;
import com.maas.image.infrastructure.persistence.mapper.ImageSpecHistoryMapper;
import com.maas.image.infrastructure.persistence.po.ImageSpecHistoryPO;
import org.springframework.stereotype.Repository;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;

/** 规约历史仓储实现。 */
@Repository
public class ImageSpecHistoryRepositoryImpl implements ImageSpecHistoryRepository {

    private final ImageSpecHistoryMapper mapper;

    public ImageSpecHistoryRepositoryImpl(ImageSpecHistoryMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public ImageSpecHistory append(ImageSpecHistory h) {
        ImageSpecHistoryPO po = toPO(h);
        po.setCreatedAt(OffsetDateTime.now());
        mapper.insert(po);
        return toDomain(po);
    }

    @Override
    public List<ImageSpecHistory> listBySpec(Long specId) {
        LambdaQueryWrapper<ImageSpecHistoryPO> q = new LambdaQueryWrapper<>();
        q.eq(ImageSpecHistoryPO::getSpecId, specId).orderByDesc(ImageSpecHistoryPO::getCreatedAt);
        return mapper.selectList(q).stream().map(this::toDomain).toList();
    }

    @Override
    public Optional<ImageSpecHistory> findById(Long id) {
        return Optional.ofNullable(toDomain(mapper.selectById(id)));
    }

    @Override
    public java.util.Map<Long, Long> countsBySpecIds(java.util.List<Long> specIds) {
        java.util.Map<Long, Long> out = new java.util.HashMap<>();
        if (specIds == null || specIds.isEmpty()) {
            return out;
        }
        QueryWrapper<ImageSpecHistoryPO> q = new QueryWrapper<>();
        q.select("spec_id", "count(*) as cnt").in("spec_id", specIds).groupBy("spec_id");
        for (var row : mapper.selectMaps(q)) {
            Object id = row.get("spec_id");
            Object cnt = row.get("cnt");
            if (id != null && cnt != null) {
                out.put(((Number) id).longValue(), ((Number) cnt).longValue());
            }
        }
        return out;
    }

    private ImageSpecHistory toDomain(ImageSpecHistoryPO po) {
        if (po == null) {
            return null;
        }
        ImageSpecHistory h = new ImageSpecHistory();
        h.setId(po.getId());
        h.setSpecId(po.getSpecId());
        h.setName(po.getName());
        h.setDescription(po.getDescription());
        h.setLabelsJson(po.getLabelsJson());
        h.setSpecJson(po.getSpecJson());
        h.setCreatedAt(po.getCreatedAt());
        return h;
    }

    private ImageSpecHistoryPO toPO(ImageSpecHistory h) {
        ImageSpecHistoryPO po = new ImageSpecHistoryPO();
        po.setId(h.getId());
        po.setSpecId(h.getSpecId());
        po.setName(h.getName());
        po.setDescription(h.getDescription());
        po.setLabelsJson(h.getLabelsJson());
        po.setSpecJson(h.getSpecJson());
        po.setCreatedAt(h.getCreatedAt());
        return po;
    }
}
