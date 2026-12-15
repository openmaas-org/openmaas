/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.artifact.domain.vo;

/**
 * 制品分页查询条件。
 *
 * @param keyword      名称关键字（模糊），可空
 * @param artifactType 制品类型，可空
 * @param stage        阶段，可空
 * @param status       状态，可空
 */
public record ArtifactQuery(String keyword, ArtifactType artifactType,
                            ArtifactStage stage, ArtifactStatus status,
                            Long baseModelId, Long sourceJobId, String missing) {
}
