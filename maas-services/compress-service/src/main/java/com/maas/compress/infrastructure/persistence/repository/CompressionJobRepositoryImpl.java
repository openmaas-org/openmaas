/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.compress.infrastructure.persistence.repository;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.maas.common.core.result.PageResult;
import com.maas.common.mybatis.SearchText;
import com.maas.compress.domain.entity.CompressionJob;
import com.maas.compress.domain.repository.CompressionJobRepository;
import com.maas.compress.domain.vo.CompressMethod;
import com.maas.compress.domain.vo.CompressStatus;
import com.maas.compress.infrastructure.persistence.converter.CompressionJobConverter;
import com.maas.compress.infrastructure.persistence.mapper.CompressionJobMapper;
import com.maas.compress.infrastructure.persistence.po.CompressionJobPO;
import org.springframework.stereotype.Repository;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

/** 压缩任务仓储实现。 */
@Repository
public class CompressionJobRepositoryImpl implements CompressionJobRepository {

    private final CompressionJobMapper mapper;

    public CompressionJobRepositoryImpl(CompressionJobMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public Optional<CompressionJob> findById(Long id) {
        return Optional.ofNullable(CompressionJobConverter.toDomain(mapper.selectById(id)));
    }

    @Override
    public CompressionJob save(CompressionJob job) {
        CompressionJobPO po = CompressionJobConverter.toPO(job);
        mapper.insert(po);
        return CompressionJobConverter.toDomain(po);
    }

    @Override
    public void update(CompressionJob job) {
        mapper.updateById(CompressionJobConverter.toPO(job));
    }

    @Override
    public PageResult<CompressionJob> page(String keyword, CompressMethod method,
                                           CompressStatus status, LocalDate createdFrom,
                                           LocalDate createdTo, long page, long size) {
        String kw = SearchText.contains(keyword);
        LambdaQueryWrapper<CompressionJobPO> wrapper = new LambdaQueryWrapper<CompressionJobPO>()
                .and(kw != null, w -> w.apply("name ILIKE {0}", kw)
                        .or().apply("cast(id as text) ILIKE {0}", kw))
                .eq(method != null, CompressionJobPO::getMethod, method == null ? null : method.wire())
                .eq(status != null, CompressionJobPO::getStatus, status == null ? null : status.wire())
                .ge(createdFrom != null, CompressionJobPO::getCreatedAt,
                        createdFrom == null ? null : createdFrom.atStartOfDay())
                .lt(createdTo != null, CompressionJobPO::getCreatedAt,
                        createdTo == null ? null : createdTo.plusDays(1).atStartOfDay())
                .orderByDesc(CompressionJobPO::getCreatedAt);
        Page<CompressionJobPO> result = mapper.selectPage(new Page<>(page, size), wrapper);
        List<CompressionJob> records = result.getRecords().stream()
                .map(CompressionJobConverter::toDomain).toList();
        return PageResult.of(result.getCurrent(), result.getSize(), result.getTotal(), records);
    }

    @Override
    public List<CompressionJob> findByStatus(CompressStatus status) {
        return mapper.selectList(new LambdaQueryWrapper<CompressionJobPO>()
                        .eq(CompressionJobPO::getStatus, status.wire())
                        .orderByAsc(CompressionJobPO::getCreatedAt)).stream()
                .map(CompressionJobConverter::toDomain).toList();
    }
}
