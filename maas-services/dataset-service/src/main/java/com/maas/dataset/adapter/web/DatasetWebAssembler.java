/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.dataset.adapter.web;

import com.maas.dataset.adapter.web.dto.DatasetResponse;
import com.maas.dataset.domain.entity.Dataset;
import com.maas.dataset.domain.entity.DatasetImportTask;
import com.maas.dataset.domain.vo.ImportStatus;

/**
 * Web 层装配器：领域对象 → 响应 DTO。
 *
 * <p>分层：adapter/web。</p>
 */
public final class DatasetWebAssembler {

    private static final com.fasterxml.jackson.databind.ObjectMapper MAPPER =
            new com.fasterxml.jackson.databind.ObjectMapper();

    private DatasetWebAssembler() {
    }

    /**
     * 数据集 → 响应。
     *
     * @param dataset  数据集
     * @param tenantId 当前请求租户 ID（domain 不感知租户，由 adapter 补充）
     * @return 响应 DTO
     */
    public static DatasetResponse toResponse(Dataset dataset, long tenantId) {
        return toResponse(dataset, null, null, tenantId);
    }

    /**
     * 领域对象 → 响应（带最近导入仓库 ID）。
     *
     * @param dataset  数据集
     * @param repoId   最近一次导入的仓库 ID，可空
     * @param tenantId 租户 ID
     * @return 响应 DTO
     */
    public static DatasetResponse toResponse(Dataset dataset, String repoId, long tenantId) {
        return toResponse(dataset, repoId, null, tenantId);
    }

    /**
     * 领域对象 → 响应（带最近导入任务）。
     *
     * @param dataset       数据集
     * @param latestImport  最近一次导入任务，可空
     * @param tenantId      租户 ID
     * @return 响应 DTO
     */
    public static DatasetResponse toResponse(Dataset dataset, DatasetImportTask latestImport, long tenantId) {
        return toResponse(dataset, null, latestImport, tenantId);
    }

    /**
     * 领域对象 → 响应（仓库 ID 优先注册值，其次最近导入任务）。
     *
     * @param dataset      数据集
     * @param repoId       仓库 ID，可空（null 时回退最近导入任务）
     * @param latestImport 最近一次导入任务，可空
     * @param tenantId     租户 ID
     * @return 响应 DTO
     */
    public static DatasetResponse toResponse(Dataset dataset, String repoId,
                                             DatasetImportTask latestImport, long tenantId) {
        String effectiveRepo = repoId;
        if (effectiveRepo == null && latestImport != null) {
            effectiveRepo = latestImport.getRepoId();
        }
        return new DatasetResponse(
                dataset.getId(), dataset.getAssetId(), tenantId, dataset.getName(), dataset.getDisplayName(),
                dataset.getTaskType() == null ? null : dataset.getTaskType().wire(),
                dataset.getModality(),
                dataset.getFormat() == null ? null : dataset.getFormat().wire(),
                dataset.getLayout(),
                dataset.getSchemaJson(), dataset.getVersion(), dataset.getIsLatest(),
                dataset.getStorageUri(), dataset.getRowCount(), dataset.getSizeBytes(),
                dataset.getChecksum(), dataset.getLabelStudioProjectId(),
                dataset.getAnnotationStatus(),
                dataset.getStatus() == null ? null : dataset.getStatus().wire(),
                dataset.getOrigin(), effectiveRepo, dataset.getDescription(),
                dataset.getCreatedAt(), dataset.getUpdatedAt(),
                dataset.getScanStatus(), dataset.getScanDisposition(), dataset.getScanReportUri(),
                dataset.getLicenseJson(), parseTags(dataset.getTagsJson()), dataset.getStatsJson(),
                dataset.getSplitJson(),
                dataset.getProvenanceJson(), dataset.getScannedAt(), dataset.getScanAckedAt(),
                dataset.getPurpose() == null ? null : dataset.getPurpose().wire(),
                dataset.getLeakageGroup(),
                dataset.getReleaseStatus() == null ? null : dataset.getReleaseStatus().wire(),
                dataset.getReleasedAt(), dataset.getWithdrawnAt(), dataset.getWithdrawnReason(),
                dataset.getManifestChecksum(), dataset.getFrozenAt(),
                toLatestImport(latestImport));
    }

    /** 标签 JSON → 列表；非法时返回空列表。 */
    private static java.util.List<String> parseTags(String json) {
        if (json == null || json.isBlank()) {
            return java.util.List.of();
        }
        try {
            return MAPPER.readValue(json, new com.fasterxml.jackson.core.type.TypeReference<>() { });
        } catch (Exception ex) {
            return java.util.List.of();
        }
    }

    /** 导入任务 → 摘要 DTO。 */
    private static DatasetResponse.LatestImport toLatestImport(DatasetImportTask task) {
        if (task == null) {
            return null;
        }
        ImportStatus status = task.getStatus();
        return new DatasetResponse.LatestImport(
                task.getId(), status == null ? null : status.wire(), task.getProgress(),
                task.getDownloadedBytes(), task.getTotalBytes(), task.getReusedBytes(),
                task.getCompletedFiles(), task.getTotalFiles(),
                task.getStartedAt(), task.getFinishedAt(), task.getUpdatedAt());
    }
}
