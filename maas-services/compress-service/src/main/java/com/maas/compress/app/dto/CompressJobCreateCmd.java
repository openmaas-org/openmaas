/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.compress.app.dto;

import com.maas.compress.domain.vo.CompressMethod;
import com.maas.compress.domain.vo.TargetQuant;

import java.util.Map;

/**
 * 压缩任务创建命令。
 *
 * @param name                 任务名
 * @param sourceModelId        源基模 ID，可空
 * @param sourceArtifactId     源制品 ID，可空
 * @param method               压缩方法
 * @param targetQuant          目标量化，可空
 * @param calibrationDatasetId 校准集数据集 ID，可空
 * @param config               压缩参数，可空
 * @param resourceSpec         资源规格，可空
 * @param failFast             无兼容 worker 时是否快速失败
 */
public record CompressJobCreateCmd(
        String name,
        Long sourceModelId,
        Long sourceArtifactId,
        CompressMethod method,
        TargetQuant targetQuant,
        Long calibrationDatasetId,
        Map<String, Object> config,
        Map<String, Object> resourceSpec,
        boolean failFast) {
}
