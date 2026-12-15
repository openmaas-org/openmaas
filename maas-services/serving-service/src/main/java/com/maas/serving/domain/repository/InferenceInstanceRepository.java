/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.serving.domain.repository;

import com.maas.common.core.result.PageResult;
import com.maas.serving.domain.entity.InferenceInstance;
import com.maas.serving.domain.vo.InferenceQuery;
import com.maas.serving.domain.vo.InstanceStatus;

import java.util.List;
import java.util.Optional;

/**
 * 推理实例仓储端口。
 *
 * <p>分层：domain 定义接口，infrastructure 实现。</p>
 */
public interface InferenceInstanceRepository {

    /**
     * 按 ID 查询。
     *
     * @param id 实例 ID
     * @return 实例，可空
     */
    Optional<InferenceInstance> findById(Long id);

    /**
     * 按名称查询最近实例（Runner 幂等）。
     *
     * @param name 端点名称
     * @return 实例，可空
     */
    Optional<InferenceInstance> findByName(String name);

    /**
     * 新增并回填 ID。
     *
     * @param instance 实例
     * @return 持久化后的实例
     */
    InferenceInstance save(InferenceInstance instance);

    /**
     * 更新。
     *
     * @param instance 实例
     */
    void update(InferenceInstance instance);

    /**
     * 分页查询。
     *
     * @param query 条件
     * @param page  页码
     * @param size  每页
     * @return 分页结果
     */
    PageResult<InferenceInstance> page(InferenceQuery query, long page, long size);

    /**
     * 按状态查询。
     *
     * @param status 状态
     * @return 列表
     */
    List<InferenceInstance> findByStatus(InstanceStatus status);

    /**
     * 目标节点活跃端点数（creating/deploying/running/stopping）。
     *
     * @param nodeName  节点 ID
     * @param excludeId 排除实例 ID，可空
     * @return 活跃数量
     */
    long countActiveByNodeName(String nodeName, Long excludeId);

    /**
     * 软删除。
     *
     * @param id 实例 ID
     */
    void softDelete(Long id);
}
