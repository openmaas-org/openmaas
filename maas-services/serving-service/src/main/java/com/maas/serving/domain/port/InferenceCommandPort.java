/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.serving.domain.port;

import com.maas.serving.domain.vo.ServeAssignment;

/**
 * 推理指令下发端口（出站）。
 *
 * <p>分层：domain 定义端口，adapter/ws 提供 WebSocket 实现。</p>
 */
public interface InferenceCommandPort {

    /**
     * 是否有在线 inference worker。
     *
     * @param tenantId 租户 ID
     * @return 在线返回 true
     */
    boolean isServerOnline(long tenantId);

    /**
     * 是否有支持指定引擎的在线推理运行时。
     *
     * @param tenantId 租户 ID
     * @param engine   引擎
     * @return 在线返回 true
     */
    boolean isServerOnline(long tenantId, String engine);

    /**
     * 当前选择的目标运行时节点。
     *
     * @param tenantId 租户
     * @return nodeId；无在线运行时返回空串
     */
    String serverNode(long tenantId);

    /**
     * 当前选择的目标运行时节点（按引擎兼容）。
     *
     * @param tenantId 租户
     * @param engine   引擎
     * @return nodeId；无兼容运行时返回空串
     */
    String serverNode(long tenantId, String engine);

    /**
     * 在线推理运行时节点列表（按亲和要求排序）。
     *
     * @param tenantId 租户
     * @param engine   引擎
     * @return nodeId 列表
     */
    java.util.List<String> serverNodes(long tenantId, String engine);

    /**
     * 下发部署任务。
     *
     * @param assignment 规格
     */
    void assignServe(ServeAssignment assignment);

    /**
     * 下发停止/取消指令。
     *
     * @param taskId 任务 ID
     * @param nodeId 目标节点，可空=兼容旧路径
     * @param reason 原因
     */
    void stopTask(String taskId, String nodeId, String reason);
}
