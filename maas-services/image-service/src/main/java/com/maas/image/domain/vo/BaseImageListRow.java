/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.image.domain.vo;

import java.time.OffsetDateTime;

/**
 * 基础镜像列表行（含冗余统计列，单表查询，避免逐行 COUNT）。
 *
 * @param id                主键
 * @param name              名称
 * @param digest            摘要
 * @param repository        仓库
 * @param tag               标签
 * @param sourceRef         源端全路径
 * @param localRef          本地仓库全路径
 * @param sizeBytes         大小
 * @param description       说明
 * @param labelsJson        标签 JSON
 * @param source            来源
 * @param license           许可
 * @param lastUpdated       上游更新时间
 * @param platformsJson     平台 JSON
 * @param vendor            厂商
 * @param accelerator       加速器
 * @param status            状态
 * @param category          分类
 * @param framework         框架
 * @param platform          平台
 * @param recommended       是否推荐
 * @param pullStatus        拉取状态
 * @param progressDoneBytes 已拉取字节
 * @param progressTotalBytes 总字节
 * @param catalogVersion    目录版本
 * @param lockedDigest      锁定摘要
 * @param publishedAt       发布时间
 * @param localAvailable    本地是否可用
 * @param scannedAt         结构分析时间（冗余）
 * @param createdAt         注册时间
 * @param updatedAt         更新时间
 * @param componentCount    构件总数（冗余）
 * @param layerCount        分层总数（冗余）
 * @param vulnCount         漏洞总数（冗余）
 * @param scanStatus        安全策略结果（冗余）
 * @param contentScanStatus 安全扫描状态（冗余）
 * @param contentScanAt     安全扫描完成时间（冗余）
 * @param artifact          是否数据制品
 */
public record BaseImageListRow(Long id, String name, String digest, String repository, String tag,
                               String sourceRef, String localRef, Long sizeBytes, String description,
                               String labelsJson, String source, String license, String lastUpdated,
                               String platformsJson, String vendor, String accelerator, String status,
                               String category, String framework, String platform, boolean recommended,
                               String pullStatus, Long progressDoneBytes, Long progressTotalBytes,
                               String catalogVersion, String lockedDigest, OffsetDateTime publishedAt,
                               boolean localAvailable, OffsetDateTime scannedAt, OffsetDateTime createdAt,
                               OffsetDateTime updatedAt, Integer componentCount, Integer layerCount,
                               Integer vulnCount, String scanStatus, String contentScanStatus,
                               OffsetDateTime contentScanAt, boolean artifact) {
}
