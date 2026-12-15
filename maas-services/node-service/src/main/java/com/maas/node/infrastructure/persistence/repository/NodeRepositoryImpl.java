/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.node.infrastructure.persistence.repository;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.maas.common.core.result.PageResult;
import com.maas.common.mybatis.SearchText;
import com.maas.node.domain.entity.Node;
import com.maas.node.domain.repository.NodeRepository;
import com.maas.node.infrastructure.persistence.converter.NodeConverter;
import com.maas.node.infrastructure.persistence.mapper.NodeMapper;
import com.maas.node.infrastructure.persistence.po.NodePO;
import org.springframework.stereotype.Repository;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;

/**
 * 节点仓储实现（MyBatis-Plus）。
 *
 * <p>分层：infrastructure。</p>
 */
@Repository
public class NodeRepositoryImpl implements NodeRepository {

    private final NodeMapper mapper;

    public NodeRepositoryImpl(NodeMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public Optional<Node> findByNodeId(String nodeId) {
        NodePO po = mapper.selectOne(new LambdaQueryWrapper<NodePO>()
                .eq(NodePO::getNodeId, nodeId).last("LIMIT 1"));
        return Optional.ofNullable(NodeConverter.toDomain(po));
    }

    @Override
    public Optional<Node> findById(Long id) {
        return Optional.ofNullable(NodeConverter.toDomain(mapper.selectById(id)));
    }

    @Override
    public Node save(Node node) {
        NodePO po = NodeConverter.toPo(node);
        mapper.insert(po);
        node.setId(po.getId());
        return node;
    }

    @Override
    public void update(Node node) {
        mapper.updateById(NodeConverter.toPo(node));
    }

    @Override
    public void touchHeartbeat(String nodeId, OffsetDateTime at, int componentCount) {
        mapper.update(null, new LambdaUpdateWrapper<NodePO>()
                .eq(NodePO::getNodeId, nodeId)
                .set(NodePO::getLastHeartbeatAt, at)
                .set(NodePO::getComponentCount, componentCount)
                .set(NodePO::getStatus, Node.STATUS_ONLINE)
                .set(NodePO::getUpdatedAt, at));
    }

    @Override
    public List<Node> listAll() {
        return mapper.selectList(new LambdaQueryWrapper<NodePO>()
                        .orderByDesc(NodePO::getRegisteredAt))
                .stream().map(NodeConverter::toDomain).toList();
    }

    @Override
    public PageResult<Node> page(String status, String keyword, boolean includeDecommissioned,
                                 long page, long size) {
        LambdaQueryWrapper<NodePO> q = new LambdaQueryWrapper<NodePO>()
                .ne(!includeDecommissioned, NodePO::getStatus, Node.STATUS_DECOMMISSIONED)
                .eq(status != null && !status.isBlank(), NodePO::getStatus, status);
        if (keyword != null && !keyword.isBlank()) {
            String kw = SearchText.contains(keyword);
            q.and(kw != null, w -> w.apply("node_id ILIKE {0}", kw)
                    .or().apply("hostname ILIKE {0}", kw));
        }
        q.orderByDesc(NodePO::getRegisteredAt);
        Page<NodePO> result = mapper.selectPage(
                new Page<>(Math.max(1, page), Math.max(1, size)), q);
        List<Node> records = result.getRecords().stream().map(NodeConverter::toDomain).toList();
        return PageResult.of(result.getCurrent(), result.getSize(), result.getTotal(), records);
    }

    @Override
    public List<Node> findByNodeIds(java.util.Collection<String> nodeIds) {
        if (nodeIds == null || nodeIds.isEmpty()) {
            return List.of();
        }
        return mapper.selectList(new LambdaQueryWrapper<NodePO>().in(NodePO::getNodeId, nodeIds))
                .stream().map(NodeConverter::toDomain).toList();
    }

    @Override
    public void softDelete(String nodeId) {
        mapper.update(null, new LambdaUpdateWrapper<NodePO>()
                .eq(NodePO::getNodeId, nodeId)
                .set(NodePO::getDeleted, 1)
                .set(NodePO::getUpdatedAt, OffsetDateTime.now()));
    }

    @Override
    public void hardDelete(String nodeId) {
        mapper.hardDeleteByNodeId(nodeId);
    }

    @Override
    public List<Node> listByStatus(String status) {
        return mapper.selectList(new LambdaQueryWrapper<NodePO>()
                        .eq(NodePO::getStatus, status))
                .stream().map(NodeConverter::toDomain).toList();
    }

    @Override
    public int markOfflineBefore(OffsetDateTime threshold) {
        return mapper.update(null, new LambdaUpdateWrapper<NodePO>()
                .eq(NodePO::getStatus, Node.STATUS_ONLINE)
                .lt(NodePO::getLastHeartbeatAt, threshold)
                .set(NodePO::getStatus, Node.STATUS_OFFLINE)
                .set(NodePO::getUpdatedAt, OffsetDateTime.now()));
    }
}
