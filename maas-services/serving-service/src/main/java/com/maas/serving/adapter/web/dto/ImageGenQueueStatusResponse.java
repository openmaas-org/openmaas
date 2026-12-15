/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.serving.adapter.web.dto;

import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;

import java.util.List;

/**
 * 图像生成任务队列状态。
 *
 * <p>分层：adapter/web。供调用方/运维做背压判断。</p>
 */
@Schema(description = "图像生成任务队列状态")
public record ImageGenQueueStatusResponse(
        @Schema(description = "queued 数量") long queued,
        @Schema(description = "leased 数量") long leased,
        @Schema(description = "loading 数量") long loading,
        @Schema(description = "running 数量") long running,
        @Schema(description = "postprocessing 数量") long postprocessing,
        @Schema(description = "队首等待秒数") long oldestQueuedSeconds,
        @Schema(description = "队列容量上限") int maxQueueLen,
        @Schema(description = "在线 worker 支持的最大边长；0=无在线 worker") int maxResolution,
        @Schema(description = "在线 imagegen-worker 数") int workerCount,
        @Schema(description = "空闲 worker 槽位") int idleWorkers,
        @Schema(description = "忙碌 worker 槽位") int busyWorkers,
        @Schema(description = "是否开启生成参考图") boolean generationReferenceEnabled,
        @Schema(description = "支持生成参考图的模型") List<String> generationReferenceModels) {

    /** 兼容旧构造。 */
    public ImageGenQueueStatusResponse(long queued, long leased, long loading, long running,
                                       long postprocessing, long oldestQueuedSeconds,
                                       int maxQueueLen, int maxResolution, int workerCount,
                                       int idleWorkers, int busyWorkers) {
        this(queued, leased, loading, running, postprocessing, oldestQueuedSeconds,
                maxQueueLen, maxResolution, workerCount, idleWorkers, busyWorkers, false, List.of());
    }
}
