/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.dataset.adapter.web.dto;

import io.swagger.v3.oas.annotations.media.Schema;

import java.time.OffsetDateTime;

/**
 * 数据集响应。
 *
 * <p>分层：adapter/web。</p>
 */
@Schema(description = "数据集详情")
public record DatasetResponse(
        @Schema(description = "版本 ID") Long id,
        @Schema(description = "逻辑资产 ID") Long assetId,
        @Schema(description = "租户 ID") Long tenantId,
        @Schema(description = "稳定 slug") String name,
        @Schema(description = "人类可读名称") String displayName,
        @Schema(description = "任务类型") String taskType,
        @Schema(description = "模态") String modality,
        @Schema(description = "文件格式") String format,
        @Schema(description = "数据布局: single/dir/shard/manifest") String layout,
        @Schema(description = "字段 schema") String schemaJson,
        @Schema(description = "数据版本号") Integer version,
        @Schema(description = "是否最新版本") Boolean isLatest,
        @Schema(description = "对象存储（Silo，MinIO 兼容）存储地址") String storageUri,
        @Schema(description = "样本行数") Long rowCount,
        @Schema(description = "数据体积（字节）") Long sizeBytes,
        @Schema(description = "sha256 校验和") String checksum,
        @Schema(description = "LabelStudio 项目 ID") Long labelStudioProjectId,
        @Schema(description = "标注状态") String annotationStatus,
        @Schema(description = "状态") String status,
        @Schema(description = "来源: huggingface/modelscope/local/oss（历史兼容 upload/import/labelstudio）") String origin,
        @Schema(description = "最近一次导入的仓库 ID") String repoId,
        @Schema(description = "描述") String description,
        @Schema(description = "创建时间") OffsetDateTime createdAt,
        @Schema(description = "更新时间") OffsetDateTime updatedAt,
        @Schema(description = "收尾扫描状态") String scanStatus,
        @Schema(description = "收尾扫描处置") String scanDisposition,
        @Schema(description = "扫描报告地址") String scanReportUri,
        @Schema(description = "许可 JSON") String licenseJson,
        @Schema(description = "标签列表") java.util.List<String> tags,
        @Schema(description = "统计 JSON") String statsJson,
        @Schema(description = "split 结构 JSON") String splitJson,
        @Schema(description = "溯源 JSON") String provenanceJson,
        @Schema(description = "扫描完成时间") OffsetDateTime scannedAt,
        @Schema(description = "确认时间") OffsetDateTime scanAckedAt,
        @Schema(description = "数据用途") String purpose,
        @Schema(description = "泄漏分组") String leakageGroup,
        @Schema(description = "发布状态") String releaseStatus,
        @Schema(description = "发布时间") OffsetDateTime releasedAt,
        @Schema(description = "撤回时间") OffsetDateTime withdrawnAt,
        @Schema(description = "撤回原因") String withdrawnReason,
        @Schema(description = "manifest SHA-256") String manifestChecksum,
        @Schema(description = "冻结时间") OffsetDateTime frozenAt,
        @Schema(description = "最近一次导入任务（进度/速率/剩余展示用）") LatestImport latestImportTask) {

    /** 最近一次导入任务摘要。 */
    @Schema(description = "导入任务摘要")
    public record LatestImport(
            @Schema(description = "任务 ID") Long taskId,
            @Schema(description = "状态") String status,
            @Schema(description = "进度 0-100") Integer progress,
            @Schema(description = "已导入字节") Long downloadedBytes,
            @Schema(description = "总字节") Long totalBytes,
            @Schema(description = "复用字节（续传/已存在，不计速率）") Long reusedBytes,
            @Schema(description = "已完成文件数") Integer completedFiles,
            @Schema(description = "文件总数") Integer totalFiles,
            @Schema(description = "开始时间") OffsetDateTime startedAt,
            @Schema(description = "结束时间") OffsetDateTime finishedAt,
            @Schema(description = "更新时间") OffsetDateTime updatedAt) {
    }
}
