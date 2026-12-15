package com.maas.image.adapter.web.dto;

import io.swagger.v3.oas.annotations.media.Schema;

import java.time.OffsetDateTime;

/**
 * 镜像产物响应（含安全摘要）。
 *
 * @param id             产物 ID
 * @param buildId        构建 ID
 * @param repository     仓库（含 host，不含 tag）
 * @param tag            标签
 * @param digest         摘要
 * @param sizeBytes      大小
 * @param builtAt        构建时间
 * @param signed         是否已签名
 * @param hasSbom        是否含 SBOM
 * @param componentCount SBOM 组件数
 * @param critical       严重漏洞数
 * @param high           高危漏洞数
 * @param medium         中危漏洞数
 * @param low            低危漏洞数
 * @param localAvailable 本地仓库是否可用（未探测为 null）
 */
@Schema(description = "镜像产物")
public record ImageArtifactResponse(Long id, Long buildId, String repository, String digest,
                                    Long sizeBytes, OffsetDateTime builtAt, boolean signed, boolean hasSbom,
                                    int componentCount, int critical, int high, int medium, int low, Boolean localAvailable, String tag) {
}
