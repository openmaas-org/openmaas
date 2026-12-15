/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.image.infrastructure.persistence.repository;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.maas.common.core.result.PageResult;
import com.maas.common.mybatis.SearchText;
import com.maas.image.domain.entity.ImageSpec;
import com.maas.image.domain.repository.ImageSpecRepository;
import com.maas.image.infrastructure.persistence.mapper.ImageSpecMapper;
import com.maas.image.infrastructure.persistence.po.ImageSpecPO;
import org.springframework.stereotype.Repository;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;

/** 镜像规约仓储实现。 */
@Repository
public class ImageSpecRepositoryImpl implements ImageSpecRepository {

    private final ImageSpecMapper mapper;

    public ImageSpecRepositoryImpl(ImageSpecMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public Optional<ImageSpec> findById(Long id) {
        return Optional.ofNullable(toDomain(mapper.selectById(id)));
    }

    @Override
    public Optional<ImageSpec> findByName(String name) {
        return Optional.ofNullable(toDomain(mapper.selectOne(
                new LambdaQueryWrapper<ImageSpecPO>().eq(ImageSpecPO::getName, name))));
    }

    @Override
    public ImageSpec save(ImageSpec spec) {
        ImageSpecPO po = toPO(spec);
        po.setCreatedAt(OffsetDateTime.now());
        mapper.insert(po);
        return toDomain(po);
    }

    @Override
    public void update(ImageSpec spec) {
        ImageSpecPO po = toPO(spec);
        po.setUpdatedAt(OffsetDateTime.now());
        mapper.updateById(po);
    }

    @Override
    public void delete(Long id) {
        mapper.deleteById(id);
    }

    @Override
    public PageResult<ImageSpec> page(String keyword, String sort, long page, long size) {
        LambdaQueryWrapper<ImageSpecPO> q = new LambdaQueryWrapper<>();
        if (keyword != null && !keyword.isBlank()) {
            String kw = SearchText.contains(keyword);
            q.and(kw != null, w -> w.apply("name ILIKE {0}", kw)
                    .or().apply("description ILIKE {0}", kw));
        }
        if ("updated".equalsIgnoreCase(sort)) {
            q.orderByDesc(ImageSpecPO::getUpdatedAt);
        } else if ("name".equalsIgnoreCase(sort)) {
            q.orderByAsc(ImageSpecPO::getName);
        } else {
            q.orderByDesc(ImageSpecPO::getCreatedAt);
        }
        Page<ImageSpecPO> result = mapper.selectPage(new Page<>(page, size), q);
        List<ImageSpec> records = result.getRecords().stream().map(this::toDomain).toList();
        return PageResult.of(result.getCurrent(), result.getSize(), result.getTotal(), records);
    }

    @Override
    public List<ImageSpec> listAll() {
        return mapper.selectList(new LambdaQueryWrapper<ImageSpecPO>().orderByAsc(ImageSpecPO::getCreatedAt))
                .stream().map(this::toDomain).toList();
    }

    private ImageSpec toDomain(ImageSpecPO po) {
        if (po == null) {
            return null;
        }
        ImageSpec s = new ImageSpec();
        s.setId(po.getId());
        s.setName(po.getName());
        s.setDescription(po.getDescription());
        s.setLabelsJson(po.getLabelsJson());
        s.setSpecJson(po.getSpecJson());
        s.setCreatedAt(po.getCreatedAt());
        s.setUpdatedAt(po.getUpdatedAt());
        s.setCreatedBy(po.getCreatedBy());
        s.setUpdatedBy(po.getUpdatedBy());
        return s;
    }

    private ImageSpecPO toPO(ImageSpec s) {
        ImageSpecPO po = new ImageSpecPO();
        po.setId(s.getId());
        po.setName(s.getName());
        po.setDescription(s.getDescription());
        po.setLabelsJson(s.getLabelsJson());
        po.setSpecJson(s.getSpecJson());
        po.setCreatedAt(s.getCreatedAt());
        po.setUpdatedAt(s.getUpdatedAt());
        po.setCreatedBy(s.getCreatedBy());
        po.setUpdatedBy(s.getUpdatedBy());
        return po;
    }
}
