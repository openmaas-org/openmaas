/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.admin.infrastructure.persistence.repository;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.maas.admin.domain.entity.Role;
import com.maas.admin.domain.repository.RoleRepository;
import com.maas.admin.infrastructure.persistence.converter.RoleConverter;
import com.maas.admin.infrastructure.persistence.mapper.RoleMapper;
import com.maas.admin.infrastructure.persistence.po.RolePO;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

/**
 * 角色仓储实现（MyBatis-Plus）。
 *
 * <p>分层：infrastructure。</p>
 */
@Repository
public class RoleRepositoryImpl implements RoleRepository {

    private final RoleMapper mapper;

    public RoleRepositoryImpl(RoleMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public List<Role> listForTenant(long tenantId) {
        return mapper.selectList(new LambdaQueryWrapper<RolePO>()
                .in(RolePO::getTenantId, 0L, tenantId)
                .orderByAsc(RolePO::getTenantId).orderByAsc(RolePO::getCode))
                .stream().map(RoleConverter::toDomain).toList();
    }

    @Override
    public Optional<Role> findByCode(long tenantId, String code) {
        RolePO po = mapper.selectOne(new LambdaQueryWrapper<RolePO>()
                .eq(RolePO::getTenantId, tenantId).eq(RolePO::getCode, code).last("LIMIT 1"));
        return Optional.ofNullable(RoleConverter.toDomain(po));
    }

    @Override
    public Optional<Role> findById(Long id) {
        return Optional.ofNullable(RoleConverter.toDomain(mapper.selectById(id)));
    }

    @Override
    public boolean existsByCode(long tenantId, String code) {
        return mapper.selectCount(new LambdaQueryWrapper<RolePO>()
                .eq(RolePO::getTenantId, tenantId).eq(RolePO::getCode, code)) > 0;
    }

    @Override
    public Role save(Role role) {
        RolePO po = RoleConverter.toPo(role);
        mapper.insert(po);
        role.setId(po.getId());
        return role;
    }

    @Override
    public void update(Role role) {
        mapper.updateById(RoleConverter.toPo(role));
    }

    @Override
    public void softDelete(Long id) {
        mapper.deleteById(id);
    }
}
