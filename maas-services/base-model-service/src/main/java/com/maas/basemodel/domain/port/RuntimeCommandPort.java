/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.basemodel.domain.port;

import com.maas.basemodel.domain.vo.PullTaskAssignment;

/**
 * 运行时指令下发端口（出站）。
 *
 * <p>分层：domain 定义端口，adapter/ws 提供基于 WebSocket 的实现，
 * app 层只依赖本接口，便于 M1 将 hub 迁移到 training-orchestration。</p>
 */
public interface RuntimeCommandPort {

    /**
     * 查询指定租户是否有在线的拉取节点。
     *
     * @param tenantId 租户 ID
     * @return 在线返回 true
     */
    boolean isPullerOnline(long tenantId);

    /**
     * 指定拉取器是否在线（nodeId 为空等价于任意在线）。
     *
     * @param tenantId 租户
     * @param nodeId   指定节点（可空）
     * @return 在线返回 true
     */
    boolean isPullerOnline(long tenantId, String nodeId);

    /**
     * 下发拉取任务；节点离线时应抛出运行时可重试异常或由上层降级为等待重派。
     *
     * @param assignment 拉取规格
     */
    void assignPullTask(PullTaskAssignment assignment);

    /**
     * 下发取消指令。
     *
     * @param taskId 任务 ID
     * @param reason 取消原因
     */
    void cancelTask(String taskId, String reason);

    /**
     * 指定租户是否有在线的收尾扫描节点（model-scanner）。
     *
     * @param tenantId 租户 ID
     * @return 在线返回 true
     */
    boolean isScannerOnline(long tenantId);

    /**
     * 下发基模收尾扫描任务。
     *
     * @param assignment 扫描规格
     */
    void assignAssetScanTask(com.maas.basemodel.domain.vo.AssetScanAssignment assignment);
}
