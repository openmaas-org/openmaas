/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.admin.infrastructure.persistence.repository;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.maas.admin.domain.entity.SystemSetting;
import com.maas.admin.domain.repository.SystemSettingRepository;
import com.maas.admin.infrastructure.persistence.converter.SystemSettingConverter;
import com.maas.admin.infrastructure.persistence.mapper.SystemSettingMapper;
import com.maas.admin.infrastructure.persistence.po.SystemSettingPO;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

/**
 * 系统设置仓储实现（MyBatis-Plus）。
 *
 * <p>分层：infrastructure。</p>
 */
@Repository
public class SystemSettingRepositoryImpl implements SystemSettingRepository {

    private final SystemSettingMapper mapper;

    public SystemSettingRepositoryImpl(SystemSettingMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public List<SystemSetting> listByTenant(long tenantId) {
        return mapper.selectList(new LambdaQueryWrapper<SystemSettingPO>()
                .eq(SystemSettingPO::getTenantId, tenantId).orderByAsc(SystemSettingPO::getConfigKey))
                .stream().map(SystemSettingConverter::toDomain).toList();
    }

    @Override
    public Optional<SystemSetting> findByKey(long tenantId, String key) {
        SystemSettingPO po = mapper.selectOne(new LambdaQueryWrapper<SystemSettingPO>()
                .eq(SystemSettingPO::getTenantId, tenantId)
                .eq(SystemSettingPO::getConfigKey, key).last("LIMIT 1"));
        return Optional.ofNullable(SystemSettingConverter.toDomain(po));
    }

    @Override
    public void upsert(SystemSetting setting) {
        SystemSettingPO po = SystemSettingConverter.toPo(setting);
        if (po.getId() == null) {
            mapper.insert(po);
            setting.setId(po.getId());
        } else {
            mapper.updateById(po);
        }
    }
}
