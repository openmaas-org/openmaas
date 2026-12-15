/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.node.infrastructure.persistence.repository;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.maas.node.domain.entity.NodeEvent;
import com.maas.node.domain.repository.NodeEventRepository;
import com.maas.node.infrastructure.persistence.mapper.NodeEventMapper;
import com.maas.node.infrastructure.persistence.po.NodeEventPO;
import org.springframework.stereotype.Repository;

import java.util.List;

/** 节点事件仓储实现。 */
@Repository
public class NodeEventRepositoryImpl implements NodeEventRepository {

    private final NodeEventMapper mapper;

    public NodeEventRepositoryImpl(NodeEventMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public void save(NodeEvent event) {
        NodeEventPO po = new NodeEventPO();
        po.setTenantId(event.getTenantId());
        po.setNodeId(event.getNodeId());
        po.setType(event.getType());
        po.setDetail(event.getDetail());
        po.setActor(event.getActor());
        mapper.insert(po);
        event.setId(po.getId());
    }

    @Override
    public List<NodeEvent> listByNode(String nodeId) {
        return mapper.selectList(new LambdaQueryWrapper<NodeEventPO>()
                        .eq(NodeEventPO::getNodeId, nodeId)
                        .orderByDesc(NodeEventPO::getCreatedAt))
                .stream().map(po -> {
                    NodeEvent e = new NodeEvent();
                    e.setId(po.getId());
                    e.setTenantId(po.getTenantId());
                    e.setNodeId(po.getNodeId());
                    e.setType(po.getType());
                    e.setDetail(po.getDetail());
                    e.setActor(po.getActor());
                    e.setCreatedAt(po.getCreatedAt());
                    return e;
                }).toList();
    }
}
