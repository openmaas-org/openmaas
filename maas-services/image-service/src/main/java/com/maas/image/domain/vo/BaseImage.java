/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.image.domain.vo;

import java.time.OffsetDateTime;

/**
 * 基础镜像视图（DB 源，全局共享）。
 *
 * @param id             主键
 * @param name           名称（如 public/base:ubuntu24.04-rocm）
 * @param digest         上游摘要
 * @param repository     仓库（不含 tag）
 * @param tag            标签
 * @param sourceRef      源端全路径
 * @param localRef       本地仓库全路径
 * @param sizeBytes      大小
 * @param description    说明
 * @param labelsJson     标签 JSON
 * @param source         来源（mirror/rebuild/self-built）
 * @param license        许可
 * @param lastUpdated    上游更新时间
 * @param platformsJson  平台 JSON
 * @param vendor         厂商（amd/nvidia/cpu）
 * @param accelerator    加速器（rocm/cuda）
 * @param status         状态（registered/pulling/mirrored/failed）
 * @param category       分类（os/runtime/training/inference/quant/tool）
 * @param framework      框架（pytorch/vllm/...）
 * @param platform       平台（linux/amd64 等）
 * @param recommended    是否推荐入门集
 * @param pullStatus     拉取状态（registered/queued/pulling/mirrored/failed/cancelled）
 * @param progressDoneBytes  已拉取字节
 * @param progressTotalBytes 总字节
 * @param catalogVersion 目录版本
 * @param lockedDigest   锁定摘要（注册/目录固定）
 * @param publishedAt    发布时间
 * @param localAvailable 本地仓库是否可用
 * @param scannedAt      最近扫描时间
 * @param createdAt      注册时间
 * @param updatedAt      更新时间
 * @param artifact       是否数据制品（非容器镜像）
 */
public record BaseImage(Long id, String name, String digest, String repository, String tag,
                        String sourceRef, String localRef, Long sizeBytes, String description,
                        String labelsJson, String source, String license, String lastUpdated,
                        String platformsJson, String vendor, String accelerator, String status,
                        String category, String framework, String platform, boolean recommended,
                        String pullStatus, Long progressDoneBytes, Long progressTotalBytes, String catalogVersion,
                        String lockedDigest, OffsetDateTime publishedAt, boolean localAvailable,
                        OffsetDateTime scannedAt, OffsetDateTime createdAt, OffsetDateTime updatedAt, boolean artifact) {
}
