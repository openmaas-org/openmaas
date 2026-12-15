/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.compress.domain.vo;

/**
 * 压缩任务下发规格（领域值对象）。
 *
 * <p>分层：domain。app 层构造，adapter/ws 转换为 WS {@code TASK_ASSIGN.spec}（compressSpec）。</p>
 *
 * @param taskId         任务 ID（字符串，等价 WS taskId）
 * @param sourceUri      源模型 MinIO 地址
 * @param method         压缩方法
 * @param targetQuant    目标量化
 * @param calibrationUri 校准集 MinIO 地址，可空
 * @param outputUri      产物输出前缀（MinIO）
 * @param sourceSizeBytes 源模型体积（字节），可空
 * @param configJson     压缩参数 JSON 字符串，可空
 */
public record CompressTaskAssignment(
        String taskId,
        String sourceUri,
        String method,
        String targetQuant,
        String calibrationUri,
        String outputUri,
        Long sourceSizeBytes,
        String configJson) {
}
