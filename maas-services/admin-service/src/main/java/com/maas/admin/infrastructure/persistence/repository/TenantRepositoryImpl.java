/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.admin.infrastructure.persistence.repository;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.maas.admin.domain.entity.Tenant;
import com.maas.admin.domain.repository.TenantRepository;
import com.maas.admin.infrastructure.persistence.converter.TenantConverter;
import com.maas.admin.infrastructure.persistence.mapper.TenantMapper;
import com.maas.admin.infrastructure.persistence.po.TenantPO;
import com.maas.common.core.result.PageResult;
import com.maas.common.mybatis.SearchText;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

/**
 * 租户仓储实现（MyBatis-Plus）。
 *
 * <p>分层：infrastructure。</p>
 */
@Repository
public class TenantRepositoryImpl implements TenantRepository {

    private final TenantMapper mapper;

    public TenantRepositoryImpl(TenantMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public Optional<Tenant> findById(Long id) {
        return Optional.ofNullable(TenantConverter.toDomain(mapper.selectById(id)));
    }

    @Override
    public Optional<Tenant> findByCode(String code) {
        TenantPO po = mapper.selectOne(new LambdaQueryWrapper<TenantPO>()
                .eq(TenantPO::getCode, code).last("LIMIT 1"));
        return Optional.ofNullable(TenantConverter.toDomain(po));
    }

    @Override
    public Optional<Tenant> findByDomain(String domain) {
        TenantPO po = mapper.selectOne(new LambdaQueryWrapper<TenantPO>()
                .eq(TenantPO::getDomain, domain).last("LIMIT 1"));
        return Optional.ofNullable(TenantConverter.toDomain(po));
    }

    @Override
    public Tenant save(Tenant tenant) {
        TenantPO po = TenantConverter.toPo(tenant);
        mapper.insert(po);
        tenant.setId(po.getId());
        return tenant;
    }

    @Override
    public void update(Tenant tenant) {
        mapper.updateById(TenantConverter.toPo(tenant));
    }

    @Override
    public void softDelete(Long id) {
        mapper.deleteById(id);
    }

    @Override
    public PageResult<Tenant> page(String keyword, String status, long page, long size) {
        LambdaQueryWrapper<TenantPO> wrapper = new LambdaQueryWrapper<TenantPO>()
                .and(SearchText.contains(keyword) != null,
                        w -> w.apply("name ILIKE {0}", SearchText.contains(keyword))
                                .or().apply("code ILIKE {0}", SearchText.contains(keyword)))
                .eq(status != null && !status.isBlank(), TenantPO::getStatus, status)
                .orderByAsc(TenantPO::getId);
        Page<TenantPO> result = mapper.selectPage(new Page<>(page, size), wrapper);
        List<Tenant> records = result.getRecords().stream().map(TenantConverter::toDomain).toList();
        return PageResult.of(page, size, result.getTotal(), records);
    }
}
