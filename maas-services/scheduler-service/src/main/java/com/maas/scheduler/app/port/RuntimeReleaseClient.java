/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.scheduler.app.port;

/**
 * 运行时释放端口（M2）：通知对应 hub 停止/卸载任务。
 *
 * <p>分层：app 定义端口，infrastructure 提供 HTTP 实现。</p>
 */
public interface RuntimeReleaseClient {

    /**
     * 下发释放（停止/卸载）。
     *
     * @param runtimeType 运行时类型（wire）
     * @param taskId      任务 ID（推理端点 ID / 训练任务 ID）
     * @return 是否成功（2xx）
     */
    boolean release(String runtimeType, String taskId);
}
