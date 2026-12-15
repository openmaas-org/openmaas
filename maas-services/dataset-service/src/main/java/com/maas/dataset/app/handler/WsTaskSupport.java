/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.dataset.app.handler;

import com.maas.dataset.domain.entity.DatasetImportTask;
import com.maas.dataset.domain.repository.DatasetImportTaskRepository;

/** WS 任务处理器公共工具。 */
final class WsTaskSupport {

    private WsTaskSupport() {
    }

    /**
     * 按字符串 taskId 加载导入任务。
     *
     * @param repository 仓储
     * @param taskId     任务 ID 字符串
     * @return 任务；非法/不存在返回 null
     */
    static DatasetImportTask load(DatasetImportTaskRepository repository, String taskId) {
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
