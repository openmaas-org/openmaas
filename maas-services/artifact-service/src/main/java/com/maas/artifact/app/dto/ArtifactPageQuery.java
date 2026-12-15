/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.artifact.app.dto;

import com.maas.artifact.domain.vo.ArtifactStage;
import com.maas.artifact.domain.vo.ArtifactStatus;
import com.maas.artifact.domain.vo.ArtifactType;

/**
 * 制品分页查询（app 层）。
 *
 * @param page         页码，1-based
 * @param size         每页条数
 * @param keyword      名称关键字
 * @param artifactType 制品类型
 * @param stage        阶段
 * @param status       状态
 */
public record ArtifactPageQuery(long page, long size, String keyword,
                                ArtifactType artifactType, ArtifactStage stage, ArtifactStatus status,
                                Long baseModelId, Long sourceJobId, String missing) {
}
