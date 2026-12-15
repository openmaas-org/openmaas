/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.image.domain.vo;

import java.time.OffsetDateTime;

/**
 * 镜像内容扫描任务。
 *
 * @param id           主键
 * @param tenantId     租户
 * @param subjectType  主体类型（base/artifact）
 * @param subjectId    主体 ID
 * @param repository   仓库
 * @param reference    引用（digest/tag）
 * @param scanType     扫描类型（sbom=仅构件、full=SBOM+漏洞）
 * @param status       状态（pending/running/succeeded/failed）
 * @param nodeId       执行节点
 * @param errorMessage 错误
 * @param createdAt    创建时间
 * @param startedAt    开始时间
 * @param finishedAt   完成时间
 */
public record ScannerTask(Long id, Long tenantId, String subjectType, Long subjectId, String repository,
                               String reference, String scanType, String status, String nodeId, String errorMessage,
                               OffsetDateTime createdAt, OffsetDateTime startedAt, OffsetDateTime finishedAt) {
}
