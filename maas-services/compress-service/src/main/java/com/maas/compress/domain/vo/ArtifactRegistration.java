/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.compress.domain.vo;

/**
 * 制品注册规格（领域值对象）。
 *
 * @param name         制品名
 * @param artifactType 制品类型（quantized）
 * @param sourceType   来源类型（compression）
 * @param sourceJobId  来源任务 ID
 * @param baseModelId  基模 ID，可空
 * @param parentArtifactId 父制品 ID，可空
 * @param storageUri   存储地址
 * @param format       格式
 * @param sizeBytes    体积，可空
 * @param checksum     校验和，可空
 * @param metricsJson  指标/参数 JSON，可空
 * @param description  描述，可空
 */
public record ArtifactRegistration(
        String name,
        String artifactType,
        String sourceType,
        Long sourceJobId,
        Long baseModelId,
        Long parentArtifactId,
        String storageUri,
        String format,
        Long sizeBytes,
        String checksum,
        String metricsJson,
        String description) {
}
