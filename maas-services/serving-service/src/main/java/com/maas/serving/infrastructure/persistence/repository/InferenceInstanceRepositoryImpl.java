/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.serving.infrastructure.persistence.repository;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.maas.common.core.result.PageResult;
import com.maas.common.mybatis.SearchText;
import com.maas.serving.domain.entity.InferenceInstance;
import com.maas.serving.domain.repository.InferenceInstanceRepository;
import com.maas.serving.domain.vo.InferenceQuery;
import com.maas.serving.domain.vo.InstanceStatus;
import com.maas.serving.infrastructure.persistence.converter.InferenceInstanceConverter;
import com.maas.serving.infrastructure.persistence.mapper.InferenceInstanceMapper;
import com.maas.serving.infrastructure.persistence.po.InferenceInstancePO;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

/**
 * 推理实例仓储实现。
 *
 * <p>分层：infrastructure。</p>
 */
@Repository
public class InferenceInstanceRepositoryImpl implements InferenceInstanceRepository {

    private final InferenceInstanceMapper mapper;

    public InferenceInstanceRepositoryImpl(InferenceInstanceMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public Optional<InferenceInstance> findById(Long id) {
        return Optional.ofNullable(InferenceInstanceConverter.toDomain(mapper.selectById(id)));
    }

    @Override
    public InferenceInstance save(InferenceInstance instance) {
        InferenceInstancePO po = InferenceInstanceConverter.toPO(instance);
        mapper.insert(po);
        return InferenceInstanceConverter.toDomain(po);
    }

    @Override
    public void update(InferenceInstance instance) {
        mapper.updateById(InferenceInstanceConverter.toPO(instance));
    }

    @Override
    public PageResult<InferenceInstance> page(InferenceQuery query, long page, long size) {
        LambdaQueryWrapper<InferenceInstancePO> wrapper = new LambdaQueryWrapper<>();
        String kw = SearchText.contains(query.keyword());
        wrapper.apply(kw != null, "name ILIKE {0}", kw)
                .eq(query.engine() != null, InferenceInstancePO::getEngine,
                        query.engine() == null ? null : query.engine().wire())
                .eq(query.status() != null, InferenceInstancePO::getStatus,
                        query.status() == null ? null : query.status().wire())
                .orderByDesc(InferenceInstancePO::getCreatedAt);
        Page<InferenceInstancePO> result = mapper.selectPage(new Page<>(page, size), wrapper);
        List<InferenceInstance> records = result.getRecords().stream()
                .map(InferenceInstanceConverter::toDomain)
                .toList();
        return PageResult.of(result.getCurrent(), result.getSize(), result.getTotal(), records);
    }

    @Override
    public Optional<InferenceInstance> findByName(String name) {
        if (name == null || name.isBlank()) {
            return Optional.empty();
        }
        return mapper.selectList(new LambdaQueryWrapper<InferenceInstancePO>()
                        .eq(InferenceInstancePO::getName, name.trim())
                        .orderByDesc(InferenceInstancePO::getId)
                        .last("limit 1"))
                .stream().findFirst().map(InferenceInstanceConverter::toDomain);
    }

    @Override
    public List<InferenceInstance> findByStatus(InstanceStatus status) {
        LambdaQueryWrapper<InferenceInstancePO> wrapper = new LambdaQueryWrapper<InferenceInstancePO>()
                .eq(InferenceInstancePO::getStatus, status.wire())
                .orderByAsc(InferenceInstancePO::getCreatedAt);
        return mapper.selectList(wrapper).stream()
                .map(InferenceInstanceConverter::toDomain)
                .toList();
    }

    @Override
    public void softDelete(Long id) {
        mapper.deleteById(id);
    }

    @Override
    public long countActiveByNodeName(String nodeName, Long excludeId) {
        if (nodeName == null || nodeName.isBlank()) {
            return 0;
        }
        LambdaQueryWrapper<InferenceInstancePO> wrapper = new LambdaQueryWrapper<InferenceInstancePO>()
                .eq(InferenceInstancePO::getNodeName, nodeName)
                .in(InferenceInstancePO::getStatus,
                        InstanceStatus.CREATING.wire(), InstanceStatus.DEPLOYING.wire(),
                        InstanceStatus.RUNNING.wire(), InstanceStatus.STOPPING.wire());
        if (excludeId != null) {
            wrapper.ne(InferenceInstancePO::getId, excludeId);
        }
        Long count = mapper.selectCount(wrapper);
        return count == null ? 0 : count;
    }
}
