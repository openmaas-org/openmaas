/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.image.domain.vo;

import java.time.OffsetDateTime;

/**
 * 镜像结构档案。
 *
 * @param id             主键
 * @param tenantId       租户
 * @param subjectType    主体类型（base/artifact）
 * @param subjectId      主体 ID
 * @param repository     仓库
 * @param digest         摘要
 * @param mediaType      manifest 媒体类型
 * @param os             操作系统
 * @param architecture   架构
 * @param variant        变体
 * @param sizeBytes      大小
 * @param layerCount     层数
 * @param configJson     镜像 config（env/entrypoint/cmd/ports/volumes/user/workdir）
 * @param sourceRef      源端全路径
 * @param localRef       本地仓库全路径
 * @param scanStatus     扫描状态（pending/structural/scanned/partial/failed）
 * @param scanner        扫描器
 * @param scannerVersion 扫描器版本
 * @param publishedAt    发布时间
 * @param scannedAt      扫描时间
 * @param platformDigests 多架构平台子 manifest 摘要（JSON 数组，可空）
 */
public record ImageProfile(Long id, Long tenantId, String subjectType, Long subjectId, String repository,
                           String digest, String mediaType, String os, String architecture, String variant,
                           Long sizeBytes, Integer layerCount, String configJson, String sourceRef,
                           String localRef, String scanStatus, String scanner, String scannerVersion,
                           OffsetDateTime publishedAt, OffsetDateTime scannedAt, String platformDigests) {
}
