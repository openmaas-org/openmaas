package com.maas.image.adapter.web.dto;

import io.swagger.v3.oas.annotations.media.Schema;

import java.time.OffsetDateTime;
import java.util.List;

/**
 * 镜像结构档案响应。
 *
 * @param repository     仓库
 * @param digest         摘要
 * @param mediaType      媒体类型
 * @param os             操作系统
 * @param architecture   架构
 * @param variant        变体
 * @param sizeBytes      大小
 * @param layerCount     层数
 * @param configJson     config JSON
 * @param sourceRef      源端全路径
 * @param localRef       本地仓库全路径
 * @param scanStatus     扫描状态
 * @param scanner        扫描器
 * @param publishedAt    发布时间
 * @param scannedAt      扫描时间
 * @param componentCount 构件数
 * @param layers         分层
 */
@Schema(description = "镜像结构档案")
public record ImageProfileResponse(String repository, String digest, String mediaType, String os,
                                   String architecture, String variant, Long sizeBytes, Integer layerCount,
                                   String configJson, String sourceRef, String localRef, String scanStatus,
                                   String scanner, OffsetDateTime publishedAt, OffsetDateTime scannedAt,
                                   long componentCount, List<ImageLayerResponse> layers) {
}
