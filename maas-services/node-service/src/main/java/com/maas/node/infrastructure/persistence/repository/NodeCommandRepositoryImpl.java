/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.node.infrastructure.persistence.repository;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.maas.node.domain.entity.NodeCommand;
import com.maas.node.domain.repository.NodeCommandRepository;
import com.maas.node.infrastructure.persistence.converter.NodeCommandConverter;
import com.maas.node.infrastructure.persistence.mapper.NodeCommandMapper;
import com.maas.node.infrastructure.persistence.po.NodeCommandPO;
import org.springframework.stereotype.Repository;

import java.time.OffsetDateTime;
import java.util.Optional;

/** 节点指令仓储实现。 */
@Repository
public class NodeCommandRepositoryImpl implements NodeCommandRepository {

    private final NodeCommandMapper mapper;

    public NodeCommandRepositoryImpl(NodeCommandMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public Optional<NodeCommand> findByCommandId(String commandId) {
        NodeCommandPO po = mapper.selectOne(new LambdaQueryWrapper<NodeCommandPO>()
                .eq(NodeCommandPO::getCommandId, commandId).last("LIMIT 1"));
        return Optional.ofNullable(NodeCommandConverter.toDomain(po));
    }

    @Override
    public void save(NodeCommand command) {
        NodeCommandPO po = NodeCommandConverter.toPo(command);
        mapper.insert(po);
        command.setId(po.getId());
    }

    @Override
    public void updateStatus(String commandId, String status, String resultJson) {
        mapper.update(null, new LambdaUpdateWrapper<NodeCommandPO>()
                .eq(NodeCommandPO::getCommandId, commandId)
                .set(NodeCommandPO::getStatus, status)
                .set(NodeCommandPO::getResultJson, resultJson)
                .set(NodeCommandPO::getUpdatedAt, OffsetDateTime.now()));
    }
}
