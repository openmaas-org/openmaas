/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.eval.infrastructure.persistence.repository;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.maas.common.core.result.PageResult;
import com.maas.common.mybatis.SearchText;
import com.maas.eval.domain.entity.EvalTask;
import com.maas.eval.domain.repository.EvalTaskRepository;
import com.maas.eval.domain.vo.EvalStatus;
import com.maas.eval.infrastructure.persistence.converter.EvalTaskConverter;
import com.maas.eval.infrastructure.persistence.mapper.EvalTaskMapper;
import com.maas.eval.infrastructure.persistence.po.EvalTaskPO;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

/** 评测任务仓储实现。 */
@Repository
public class EvalTaskRepositoryImpl implements EvalTaskRepository {

    private final EvalTaskMapper mapper;

    public EvalTaskRepositoryImpl(EvalTaskMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public Optional<EvalTask> findById(Long id) {
        return Optional.ofNullable(EvalTaskConverter.toDomain(mapper.selectById(id)));
    }

    @Override
    public EvalTask save(EvalTask task) {
        EvalTaskPO po = EvalTaskConverter.toPO(task);
        mapper.insert(po);
        return EvalTaskConverter.toDomain(po);
    }

    @Override
    public void update(EvalTask task) {
        mapper.updateById(EvalTaskConverter.toPO(task));
    }

    @Override
    public PageResult<EvalTask> page(String keyword, EvalStatus status, long page, long size) {
        LambdaQueryWrapper<EvalTaskPO> wrapper = new LambdaQueryWrapper<EvalTaskPO>()
                .apply(SearchText.contains(keyword) != null, "name ILIKE {0}", SearchText.contains(keyword))
                .eq(status != null, EvalTaskPO::getStatus, status == null ? null : status.wire())
                .orderByDesc(EvalTaskPO::getCreatedAt);
        Page<EvalTaskPO> result = mapper.selectPage(new Page<>(page, size), wrapper);
        List<EvalTask> records = result.getRecords().stream().map(EvalTaskConverter::toDomain).toList();
        return PageResult.of(result.getCurrent(), result.getSize(), result.getTotal(), records);
    }
}
