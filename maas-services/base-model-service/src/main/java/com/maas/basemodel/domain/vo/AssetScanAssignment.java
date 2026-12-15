/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.basemodel.domain.vo;

/**
 * 基模收尾扫描任务下发规格（领域值对象）。
 *
 * <p>分层：domain。app 构造，adapter/ws 转为 {@code TASK_ASSIGN.assetScanSpec}。</p>
 *
 * @param taskId        扫描任务 ID（字符串）
 * @param baseModelId   基模 ID
 * @param revision      版本
 * @param storagePrefix 扫描根前缀 s3://bucket/prefix/
 * @param subPath       相对子路径，可空
 */
public record AssetScanAssignment(
        String taskId,
        Long baseModelId,
        String revision,
        String storagePrefix,
        String subPath) {
}
