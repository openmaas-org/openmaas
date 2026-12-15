/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.node.domain.repository;

import com.maas.common.core.result.PageResult;
import com.maas.node.domain.entity.NodeComponent;

import java.util.List;
import java.util.Optional;

/**
 * 组件实例仓储端口。
 *
 * <p>分层：domain。</p>
 */
public interface NodeComponentRepository {

    /** 按组件业务标识查询。 */
    Optional<NodeComponent> findByComponentId(String componentId);

    /** 某节点的组件列表。 */
    List<NodeComponent> listByNodeId(String nodeId);

    /** 全部组件（跨节点）。 */
    List<NodeComponent> listAll();

    /**
     * 分页查询组件（DB 级分页；默认过滤已移除）。
     *
     * @param includeRemoved 是否包含已移除组件
     * @param page           页码（1-based）
     * @param size           每页条数
     * @return 分页结果
     */
    PageResult<NodeComponent> page(boolean includeRemoved, long page, long size);

    /**
     * 带筛选的分页查询（数据库执行，支持全范围搜索）。
     *
     * @param includeRemoved 是否包含已移除
     * @param keyword        名称/组件 ID 关键字
     * @param roles          角色集合（调用方已展开别名）
     * @param nodeId         节点
     * @param status         状态
     * @param kind           service/job；空=全部
     * @param page           页码
     * @param size           每页条数
     * @return 分页结果
     */
    PageResult<NodeComponent> page(boolean includeRemoved, String keyword, List<String> roles,
                                   String nodeId, String status, String kind, String archived,
                                   long page, long size);

    /** 按角色/状态聚合（全局，用于角色视图）。 */
    List<java.util.Map<String, Object>> roleStatusCounts(boolean includeRemoved, String keyword,
                                                        List<String> roles, String nodeId,
                                                        String status, String kind, String archived);

    /** 查询超过保留时间的终态/未知作业组件。 */
    List<NodeComponent> findExpiredJobs(java.time.OffsetDateTime before, int limit);

    /** 新增并回填主键。 */
    NodeComponent save(NodeComponent component);

    /** 更新。 */
    void update(NodeComponent component);

    /** 更新容器实例信息（按 componentId，规避乐观锁）。 */
    void updateInstance(String componentId, String imageDigest, String imagePlatform, String restartPolicy,
                        java.time.OffsetDateTime lastStartedAt, String health, String containerId);

    /** 物理删除某节点全部组件（purge）。 */
    void hardDeleteByNode(String nodeId);

    /** 物理删除单个组件（purge/僵尸清理）。 */
    void hardDelete(String componentId);

    /** 逻辑删除单个组件（置删除位，隐藏且抑制自愈）。 */
    void logicDelete(String componentId);

    /** 该节点是否已存在该角色（含逻辑删除，用于自愈抑制）。 */
    boolean roleExistsIncludingDeleted(String nodeId, String role);
}
