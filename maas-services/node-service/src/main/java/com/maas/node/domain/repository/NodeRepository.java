/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.node.domain.repository;

import com.maas.common.core.result.PageResult;
import com.maas.node.domain.entity.Node;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;

/**
 * 节点仓储端口。
 *
 * <p>分层：domain 定义接口，infrastructure 实现。</p>
 */
public interface NodeRepository {

    /** 按节点业务标识查询。 */
    Optional<Node> findByNodeId(String nodeId);

    /** 按主键查询。 */
    Optional<Node> findById(Long id);

    /** 新增并回填主键。 */
    Node save(Node node);

    /** 更新（全字段）。 */
    void update(Node node);

    /** 刷新心跳与组件数。 */
    void touchHeartbeat(String nodeId, OffsetDateTime at, int componentCount);

    /** 全部节点（按注册时间倒序）。 */
    List<Node> listAll();

    /**
     * 分页查询节点（DB 级过滤/分页；关键字匹配 nodeId/hostname）。
     *
     * @param status                状态过滤，可空
     * @param keyword               关键字，可空
     * @param includeDecommissioned 是否包含已下线节点
     * @param page                  页码（1-based）
     * @param size                  每页条数
     * @return 分页结果
     */
    PageResult<Node> page(String status, String keyword, boolean includeDecommissioned, long page, long size);

    /** 按业务标识批量查询（避免 N+1）。 */
    List<Node> findByNodeIds(java.util.Collection<String> nodeIds);

    /** 软删除节点。 */
    void softDelete(String nodeId);

    /** 物理删除节点（purge）。 */
    void hardDelete(String nodeId);

    /** 按状态查询。 */
    List<Node> listByStatus(String status);

    /** 将超过阈值未心跳的在线节点置为离线，返回影响行数。 */
    int markOfflineBefore(OffsetDateTime threshold);
}
