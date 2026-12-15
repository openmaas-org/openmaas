/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.node.adapter.web.dto;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * 可运行作业的候选节点（内部，供多机训练编排 / 镜像构建调度）。分层：adapter/web。
 *
 * <p>算力字段用于构建调度“原生优先 + 空闲/算力兜底”排序；缺失（能力未上报）时为 null。</p>
 */
@Schema(description = "候选节点")
public record NodeCandidateResponse(
        @Schema(description = "节点 ID") String nodeId,
        @Schema(description = "可达地址（ip/hostname）") String address,
        @Schema(description = "厂商 nvidia/amd/intel/cpu") String vendor,
        @Schema(description = "架构 amd64/arm64") String architecture,
        @Schema(description = "逻辑 CPU 核数") Integer cpuCores,
        @Schema(description = "内存总量（MiB）") Long memoryMiB,
        @Schema(description = "加速器数量") Integer gpuCount,
        @Schema(description = "加速器型号（首个）") String gpuModel,
        @Schema(description = "加速器显存总量（MiB，首个）") Long gpuMemoryMiB,
        @Schema(description = "可用内存（MiB，心跳快照）") Long memFreeMiB,
        @Schema(description = "可用磁盘（MiB，心跳快照）") Long diskFreeMiB) {

    /** 兼容旧调用：仅基础字段。 */
    public NodeCandidateResponse(String nodeId, String address, String vendor, String architecture) {
        this(nodeId, address, vendor, architecture, null, null, null, null, null, null, null);
    }
}
