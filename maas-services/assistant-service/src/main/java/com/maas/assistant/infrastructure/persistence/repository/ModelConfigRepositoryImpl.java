/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.assistant.infrastructure.persistence.repository;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.maas.assistant.domain.entity.ModelConfig;
import com.maas.assistant.domain.repository.ModelConfigRepository;
import com.maas.assistant.infrastructure.persistence.converter.ModelConfigConverter;
import com.maas.assistant.infrastructure.persistence.mapper.ModelConfigMapper;
import com.maas.assistant.infrastructure.persistence.po.ModelConfigPO;
import org.springframework.stereotype.Repository;

import java.util.Optional;

/**
 * 模型配置仓储实现（MyBatis-Plus）。
 *
 * <p>分层：infrastructure。租户条件由拦截器自动注入；系统默认查询走忽略租户的 Mapper 方法。</p>
 */
@Repository
public class ModelConfigRepositoryImpl implements ModelConfigRepository {

    private final ModelConfigMapper mapper;

    public ModelConfigRepositoryImpl(ModelConfigMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public Optional<ModelConfig> findByProvider(String provider) {
        ModelConfigPO po = mapper.selectOne(new LambdaQueryWrapper<ModelConfigPO>()
                .eq(ModelConfigPO::getProvider, provider)
                .last("LIMIT 1"));
        return Optional.ofNullable(ModelConfigConverter.toDomain(po));
    }

    @Override
    public Optional<ModelConfig> findSystemDefault(String provider) {
        return Optional.ofNullable(ModelConfigConverter.toDomain(mapper.selectSystemDefault(provider)));
    }

    @Override
    public ModelConfig save(ModelConfig config) {
        ModelConfigPO po = ModelConfigConverter.toPo(config);
        mapper.insert(po);
        config.setId(po.getId());
        return config;
    }

    @Override
    public void update(ModelConfig config) {
        mapper.updateById(ModelConfigConverter.toPo(config));
    }
}
