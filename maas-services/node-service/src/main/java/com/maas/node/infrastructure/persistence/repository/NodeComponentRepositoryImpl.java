/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.node.infrastructure.persistence.repository;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.maas.common.core.result.PageResult;
import com.maas.common.mybatis.SearchText;
import com.maas.node.domain.entity.NodeComponent;
import com.maas.node.domain.repository.NodeComponentRepository;
import com.maas.node.infrastructure.persistence.converter.NodeComponentConverter;
import com.maas.node.infrastructure.persistence.mapper.NodeComponentMapper;
import com.maas.node.infrastructure.persistence.po.NodeComponentPO;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

/** 组件实例仓储实现。 */
@Repository
public class NodeComponentRepositoryImpl implements NodeComponentRepository {

    private final NodeComponentMapper mapper;

    public NodeComponentRepositoryImpl(NodeComponentMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public Optional<NodeComponent> findByComponentId(String componentId) {
        NodeComponentPO po = mapper.selectOne(new LambdaQueryWrapper<NodeComponentPO>()
                .eq(NodeComponentPO::getComponentId, componentId).last("LIMIT 1"));
        return Optional.ofNullable(NodeComponentConverter.toDomain(po));
    }

    @Override
    public List<NodeComponent> listByNodeId(String nodeId) {
        return mapper.selectList(new LambdaQueryWrapper<NodeComponentPO>()
                        .eq(NodeComponentPO::getNodeId, nodeId)
                        .orderByAsc(NodeComponentPO::getName))
                .stream().map(NodeComponentConverter::toDomain).toList();
    }

    @Override
    public List<NodeComponent> listAll() {
        return mapper.selectList(new LambdaQueryWrapper<NodeComponentPO>()
                        .orderByAsc(NodeComponentPO::getNodeId).orderByAsc(NodeComponentPO::getName))
                .stream().map(NodeComponentConverter::toDomain).toList();
    }


    @Override
    public PageResult<NodeComponent> page(boolean includeRemoved, String keyword, List<String> roles,
                                          String nodeId, String status, String kind, String archived,
                                          long page, long size) {
        LambdaQueryWrapper<NodeComponentPO> q = new LambdaQueryWrapper<NodeComponentPO>()
                .ne(!includeRemoved, NodeComponentPO::getStatus, NodeComponent.STATUS_REMOVED);
        if (keyword != null && !keyword.isBlank()) {
            String value = keyword.trim();
            String kw = SearchText.contains(value);
            q.and(kw != null, w -> w.apply("name ILIKE {0}", kw)
                    .or().apply("component_id ILIKE {0}", kw));
        }
        if (roles != null && !roles.isEmpty()) {
            q.in(NodeComponentPO::getRole, roles);
        }
        if (nodeId != null && !nodeId.isBlank()) {
            q.eq(NodeComponentPO::getNodeId, nodeId.trim());
        }
        if (status != null && !status.isBlank()) {
            q.eq(NodeComponentPO::getStatus, status.trim());
        }
        if ("job".equalsIgnoreCase(kind)) {
            q.apply(JOB_PREDICATE);
        } else if ("service".equalsIgnoreCase(kind)) {
            q.apply("NOT " + JOB_PREDICATE);
        }
        if ("active".equalsIgnoreCase(archived)) {
            q.isNull(NodeComponentPO::getArchivedAt);
        } else if ("archived".equalsIgnoreCase(archived)) {
            q.isNotNull(NodeComponentPO::getArchivedAt);
        }
        q.orderByAsc(NodeComponentPO::getNodeId).orderByAsc(NodeComponentPO::getName);
        Page<NodeComponentPO> result = mapper.selectPage(
                new Page<>(Math.max(1, page), Math.max(1, size)), q);
        List<NodeComponent> records = result.getRecords().stream()
                .map(NodeComponentConverter::toDomain).toList();
        return PageResult.of(result.getCurrent(), result.getSize(), result.getTotal(), records);
    }

    @Override
    public List<java.util.Map<String, Object>> roleStatusCounts(boolean includeRemoved, String keyword,
                                                               List<String> roles, String nodeId,
                                                               String status, String kind, String archived) {
        QueryWrapper<NodeComponentPO> q = new QueryWrapper<NodeComponentPO>()
                .select("role", "status", "COUNT(*) AS cnt")
                .ne(!includeRemoved, "status", NodeComponent.STATUS_REMOVED);
        if (keyword != null && !keyword.isBlank()) {
            String value = keyword.trim();
            String kw = SearchText.contains(value);
            q.and(kw != null, w -> w.apply("name ILIKE {0}", kw)
                    .or().apply("component_id ILIKE {0}", kw));
        }
        if (roles != null && !roles.isEmpty()) {
            q.in("role", roles);
        }
        if (nodeId != null && !nodeId.isBlank()) {
            q.eq("node_id", nodeId.trim());
        }
        if (status != null && !status.isBlank()) {
            q.eq("status", status.trim());
        }
        if ("job".equalsIgnoreCase(kind)) {
            q.apply(JOB_PREDICATE);
        } else if ("service".equalsIgnoreCase(kind)) {
            q.apply("NOT " + JOB_PREDICATE);
        }
        if ("active".equalsIgnoreCase(archived)) {
            q.isNull("archived_at");
        } else if ("archived".equalsIgnoreCase(archived)) {
            q.isNotNull("archived_at");
        }
        q.groupBy("role", "status");
        return mapper.selectMaps(q);
    }

    @Override
    public List<NodeComponent> findExpiredJobs(java.time.OffsetDateTime before, int limit) {
        LambdaQueryWrapper<NodeComponentPO> q = new LambdaQueryWrapper<NodeComponentPO>()
                .apply(JOB_PREDICATE)
                .isNull(NodeComponentPO::getArchivedAt)
                .in(NodeComponentPO::getStatus, List.of(
                        NodeComponent.STATUS_UNKNOWN, "stopped", "failed"))
                .lt(NodeComponentPO::getUpdatedAt, before)
                .orderByAsc(NodeComponentPO::getUpdatedAt)
                .last("LIMIT " + Math.max(1, Math.min(limit, 500)));
        return mapper.selectList(q).stream().map(NodeComponentConverter::toDomain).toList();
    }

    private static final String JOB_PREDICATE =
            "(LOWER(name) LIKE '%job-%' OR COALESCE(restart_policy, '') = 'no')";

    @Override
    public PageResult<NodeComponent> page(boolean includeRemoved, long page, long size) {
        LambdaQueryWrapper<NodeComponentPO> q = new LambdaQueryWrapper<NodeComponentPO>()
                .ne(!includeRemoved, NodeComponentPO::getStatus, NodeComponent.STATUS_REMOVED)
                .orderByAsc(NodeComponentPO::getNodeId).orderByAsc(NodeComponentPO::getName);
        Page<NodeComponentPO> result = mapper.selectPage(
                new Page<>(Math.max(1, page), Math.max(1, size)), q);
        List<NodeComponent> records = result.getRecords().stream()
                .map(NodeComponentConverter::toDomain).toList();
        return PageResult.of(result.getCurrent(), result.getSize(), result.getTotal(), records);
    }

    @Override
    public NodeComponent save(NodeComponent component) {
        NodeComponentPO po = NodeComponentConverter.toPo(component);
        mapper.insert(po);
        component.setId(po.getId());
        return component;
    }

    @Override
    public void logicDelete(String componentId) {
        mapper.delete(new com.baomidou.mybatisplus.core.conditions.query.QueryWrapper<NodeComponentPO>()
                .eq("component_id", componentId));
    }

    @Override
    public boolean roleExistsIncludingDeleted(String nodeId, String role) {
        return mapper.countRoleIncludingDeleted(nodeId, role) > 0;
    }

    @Override
    public void hardDelete(String componentId) {
        mapper.hardDeleteByComponentId(componentId);
    }

    @Override
    public void hardDeleteByNode(String nodeId) {
        mapper.hardDeleteByNodeId(nodeId);
    }

    @Override
    public void updateInstance(String componentId, String imageDigest, String imagePlatform, String restartPolicy,
                               java.time.OffsetDateTime lastStartedAt, String health, String containerId) {
        com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper<NodeComponentPO> w =
                new com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper<>();
        w.eq("component_id", componentId);
        if (imageDigest != null) w.set("image_digest", imageDigest);
        if (imagePlatform != null) w.set("image_platform", imagePlatform);
        if (restartPolicy != null) w.set("restart_policy", restartPolicy);
        if (lastStartedAt != null) w.set("last_started_at", lastStartedAt);
        if (health != null) w.set("health", health);
        if (containerId != null) w.set("container_id", containerId);
        w.set("updated_at", java.time.OffsetDateTime.now());
        mapper.update(null, w);
    }

    @Override
    public void update(NodeComponent component) {
        mapper.updateById(NodeComponentConverter.toPo(component));
    }
}
