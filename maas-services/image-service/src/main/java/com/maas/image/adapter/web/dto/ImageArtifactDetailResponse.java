package com.maas.image.adapter.web.dto;

import io.swagger.v3.oas.annotations.media.Schema;

import java.time.OffsetDateTime;

/**
 * 镜像产物详情响应。
 *
 * @param id         产物 ID
 * @param buildId    构建 ID
 * @param repository 仓库（含 host，不含 tag）
 * @param tag        标签
 * @param digest     摘要
 * @param sizeBytes  大小
 * @param builtAt    构建时间
 * @param sbomJson   SBOM 原始 JSON
 * @param scanJson   漏洞扫描原始 JSON
 * @param signature  签名引用
 * @param structureScannedAt 结构分析时间
 * @param contentScanStatus  安全扫描状态（none/pending/running/succeeded/failed/cancelled）
 * @param contentScanAt      安全扫描时间
 * @param contentScanTaskId  活动安全扫描任务 ID
 * @param contentScanError   安全扫描失败原因
 */
@Schema(description = "镜像产物详情")
public record ImageArtifactDetailResponse(Long id, Long buildId, String repository, String digest,
                                          Long sizeBytes, OffsetDateTime builtAt, String sbomJson,
                                          String scanJson, String signature, OffsetDateTime structureScannedAt,
                                          String contentScanStatus, OffsetDateTime contentScanAt,
                                          Long contentScanTaskId, String contentScanError, String tag) {
}
