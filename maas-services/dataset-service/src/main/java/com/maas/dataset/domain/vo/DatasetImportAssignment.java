/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.dataset.domain.vo;

import java.util.List;

/**
 * 数据集导入任务下发规格（领域值对象）。
 *
 * <p>分层：domain。adapter/ws 转换为 WS {@code TASK_ASSIGN.spec}（复用 pullSpec 结构）。</p>
 *
 * @param taskId         任务 ID（字符串）
 * @param source         来源（M0 仅 hf）
 * @param repoId         HF 数据集仓库 ID
 * @param revision       版本，可空
 * @param files          文件通配符列表，可空=全量
 * @param targetUri      目标 MinIO 前缀
 * @param secretRef      HF Token 引用名
 * @param timeoutSeconds 超时秒数
 */
public record DatasetImportAssignment(
        String taskId,
        String source,
        String repoId,
        String revision,
        List<String> files,
        String targetUri,
        String secretRef,
        int timeoutSeconds) {
}
