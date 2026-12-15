/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.basemodel.app.handler;

import com.maas.basemodel.domain.entity.ModelPullTask;
import com.maas.basemodel.domain.repository.ModelPullTaskRepository;

/**
 * WS 任务处理器公共工具。
 *
 * <p>分层：app。集中 taskId 解析与加载，避免各 handler 重复。</p>
 */
final class WsTaskSupport {

    private WsTaskSupport() {
    }

    /**
     * 按字符串 taskId 加载任务。
     *
     * @param repository 仓储
     * @param taskId     任务 ID 字符串
     * @return 任务；ID 非法或不存在时返回 null
     */
    static ModelPullTask load(ModelPullTaskRepository repository, String taskId) {
        if (taskId == null || taskId.isBlank()) {
            return null;
        }
        try {
            return repository.findById(Long.valueOf(taskId)).orElse(null);
        } catch (NumberFormatException ex) {
            return null;
        }
    }
}
