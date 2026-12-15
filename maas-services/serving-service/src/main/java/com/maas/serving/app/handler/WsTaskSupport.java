/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.serving.app.handler;

import com.maas.serving.domain.entity.InferenceInstance;
import com.maas.serving.domain.repository.InferenceInstanceRepository;

/**
 * WS 任务处理器公共工具。
 *
 * <p>分层：app。</p>
 */
final class WsTaskSupport {

    private WsTaskSupport() {
    }

    /**
     * 按 taskId 加载实例。
     *
     * @param repository 仓储
     * @param taskId     任务 ID
     * @return 实例；非法/不存在返回 null
     */
    static InferenceInstance load(InferenceInstanceRepository repository, String taskId) {
        if (taskId == null || taskId.isBlank()) {
            return null;
        }
        try {
            return repository.findById(Long.valueOf(taskId)).orElse(null);
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    /** 上报节点是否仍是实例当前绑定节点；避免旧节点迟到 ACK/ERROR 覆盖新部署。 */
    static boolean ownedByNode(InferenceInstance instance, String nodeId) {
        return nodeId == null || nodeId.isBlank() || instance.getNodeName() == null
                || nodeId.equals(instance.getNodeName());
    }
}
