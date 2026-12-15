/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.training.domain.port;

import com.maas.training.domain.vo.TrainingTaskAssignment;

/**
 * 运行时训练指令下发端口（出站）。
 *
 * <p>分层：domain 定义端口，adapter/ws 提供基于 WebSocket 的实现。</p>
 */
public interface TrainingCommandPort {

    /**
     * 查询指定租户是否有在线训练节点。
     *
     * @param tenantId 租户 ID
     * @return 在线返回 true
     */
    boolean isTrainerOnline(long tenantId);

    /**
     * 下发训练任务。
     *
     * @param assignment 训练规格
     */
    void assignTrainTask(TrainingTaskAssignment assignment);

    /**
     * 下发取消指令。
     *
     * @param taskId 任务 ID
     * @param reason 取消原因
     */
    void cancelTask(String taskId, String reason);

    /**
     * 请求运行时手动保存检查点。
     *
     * @param taskId 任务 ID
     */
    void requestSaveCheckpoint(String taskId);

    /**
     * 请求运行时手动保存检查点（定向到任务所在节点，避免多训练节点时投递错会话）。
     *
     * @param taskId 任务 ID
     * @param nodeId 任务所在节点 ID（可空：回退任意在线训练节点）
     */
    default void requestSaveCheckpoint(String taskId, String nodeId) {
        requestSaveCheckpoint(taskId);
    }

    /**
     * 暂停训练：请求运行时优雅停止（完成当前 step 并保存检查点后释放显存）。
     *
     * @param taskId 任务 ID
     */
    void pauseTask(String taskId);

    /**
     * 暂停训练（定向到任务所在节点）。
     *
     * @param taskId 任务 ID
     * @param nodeId 任务所在节点 ID（可空：回退任意在线训练节点）
     */
    default void pauseTask(String taskId, String nodeId) {
        pauseTask(taskId);
    }
}
