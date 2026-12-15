/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.dataset.domain.port;

import com.maas.dataset.domain.vo.DatasetImportAssignment;

/**
 * 数据集导入指令下发端口（出站）。
 *
 * <p>分层：domain 定义端口，adapter/ws 基于 WebSocket 实现。</p>
 */
public interface DatasetImportCommandPort {

    /**
     * 指定租户是否有在线导入节点。
     *
     * @param tenantId 租户 ID
     * @return 在线返回 true
     */
    boolean isImporterOnline(long tenantId);

    /**
     * 下发导入任务。
     *
     * @param assignment 导入规格
     */
    void assignImportTask(DatasetImportAssignment assignment);

    /**
     * 下发取消指令。
     *
     * @param taskId 任务 ID
     * @param reason 取消原因
     */
    void cancelTask(String taskId, String reason);
}
