/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.compress.domain.port;

import com.maas.compress.domain.vo.CompressTaskAssignment;

/**
 * 运行时压缩指令下发端口（出站）。
 *
 * <p>分层：domain 定义端口，adapter/ws 提供基于 WebSocket 的实现。</p>
 */
public interface CompressCommandPort {

    /**
     * 查询指定租户是否有在线压缩节点。
     *
     * @param tenantId 租户 ID
     * @return 在线返回 true
     */
    boolean isCompressorOnline(long tenantId);

    /** 是否有能承接指定方法的在线压缩节点。 */
    boolean isCompressorOnline(long tenantId, String method);

    /**
     * 下发压缩任务。
     *
     * @param assignment 压缩规格
     */
    void assignCompressTask(CompressTaskAssignment assignment);

    /**
     * 下发取消指令。
     *
     * @param taskId 任务 ID
     * @param reason 取消原因
     */
    void cancelTask(String taskId, String reason);
}
