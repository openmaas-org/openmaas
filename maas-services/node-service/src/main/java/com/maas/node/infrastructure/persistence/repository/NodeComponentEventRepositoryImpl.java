/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.node.infrastructure.persistence.repository;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.maas.node.domain.repository.NodeComponentEventRepository;
import com.maas.node.domain.vo.ComponentEvent;
import com.maas.node.infrastructure.persistence.mapper.NodeComponentEventMapper;
import com.maas.node.infrastructure.persistence.po.NodeComponentEventPO;
import org.springframework.stereotype.Repository;

import java.time.OffsetDateTime;
import java.util.List;

/** 组件事件仓储实现。 */
@Repository
public class NodeComponentEventRepositoryImpl implements NodeComponentEventRepository {

    private final NodeComponentEventMapper mapper;

    public NodeComponentEventRepositoryImpl(NodeComponentEventMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public void append(Long tenantId, String componentId, String type, String detail, String actor, String reason) {
        NodeComponentEventPO po = new NodeComponentEventPO();
        po.setTenantId(tenantId == null ? 0L : tenantId);
        po.setComponentId(componentId);
        po.setType(type);
        po.setDetail(detail);
        po.setActor(actor);
        po.setReason(reason);
        po.setCreatedAt(OffsetDateTime.now());
        mapper.insert(po);
    }

    @Override
    public List<ComponentEvent> listByComponent(String componentId) {
        QueryWrapper<NodeComponentEventPO> q = new QueryWrapper<>();
        q.eq("component_id", componentId).orderByDesc("id").last("limit 200");
        return mapper.selectList(q).stream()
                .map(po -> new ComponentEvent(po.getType(), po.getDetail(), po.getActor(), po.getReason(),
                        po.getCreatedAt()))
                .toList();
    }
}
