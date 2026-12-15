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
import com.maas.eval.domain.entity.EvalSet;
import com.maas.eval.domain.repository.EvalSetRepository;
import com.maas.eval.infrastructure.persistence.converter.EvalSetConverter;
import com.maas.eval.infrastructure.persistence.mapper.EvalSetMapper;
import com.maas.eval.infrastructure.persistence.po.EvalSetPO;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

/** 金标集仓储实现。 */
@Repository
public class EvalSetRepositoryImpl implements EvalSetRepository {

    private final EvalSetMapper mapper;

    public EvalSetRepositoryImpl(EvalSetMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public Optional<EvalSet> findById(Long id) {
        return Optional.ofNullable(EvalSetConverter.toDomain(mapper.selectById(id)));
    }

    @Override
    public Optional<EvalSet> findByCodeAndVersion(String code, Integer version) {
        LambdaQueryWrapper<EvalSetPO> wrapper = new LambdaQueryWrapper<EvalSetPO>()
                .eq(EvalSetPO::getCode, code).eq(EvalSetPO::getVersion, version);
        List<EvalSetPO> list = mapper.selectList(wrapper);
        return list.isEmpty() ? Optional.empty() : Optional.ofNullable(EvalSetConverter.toDomain(list.get(0)));
    }

    @Override
    public EvalSet save(EvalSet evalSet) {
        EvalSetPO po = EvalSetConverter.toPO(evalSet);
        mapper.insert(po);
        return EvalSetConverter.toDomain(po);
    }

    @Override
    public PageResult<EvalSet> page(String keyword, long page, long size) {
        LambdaQueryWrapper<EvalSetPO> wrapper = new LambdaQueryWrapper<EvalSetPO>()
                .apply(SearchText.contains(keyword) != null, "name ILIKE {0}", SearchText.contains(keyword))
                .orderByDesc(EvalSetPO::getCreatedAt);
        Page<EvalSetPO> result = mapper.selectPage(new Page<>(page, size), wrapper);
        List<EvalSet> records = result.getRecords().stream().map(EvalSetConverter::toDomain).toList();
        return PageResult.of(result.getCurrent(), result.getSize(), result.getTotal(), records);
    }

    @Override
    public void softDelete(Long id) {
        mapper.deleteById(id);
    }
}
