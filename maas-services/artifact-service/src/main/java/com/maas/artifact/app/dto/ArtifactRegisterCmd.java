/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.artifact.app.dto;

import com.maas.artifact.domain.vo.ArtifactType;

/**
 * 制品注册命令（app 层）。
 *
 * @param name            制品名
 * @param artifactType    制品类型
 * @param sourceType      来源类型
 * @param sourceJobId     来源任务 ID，可空
 * @param baseModelId     基模 ID，可空
 * @param parentArtifactId 父制品 ID，可空
 * @param storageUri      存储地址
 * @param format          格式，可空
 * @param sizeBytes       体积，可空
 * @param checksum        校验和，可空
 * @param sourceHash      来源指纹，可空
 * @param metricsJson     指标/超参 JSON，可空
 * @param mode            运行模式，可空
 * @param precision       精度，可空
 * @param filesJson       产物文件清单 JSON 数组，可空
 * @param description     描述，可空
 */
public record ArtifactRegisterCmd(
        String name,
        ArtifactType artifactType,
        String sourceType,
        Long sourceJobId,
        Long baseModelId,
        Long parentArtifactId,
        String storageUri,
        String format,
        Long sizeBytes,
        String checksum,
        String sourceHash,
        String metricsJson,
        String mode,
        String precision,
        String filesJson,
        String description) {
}
