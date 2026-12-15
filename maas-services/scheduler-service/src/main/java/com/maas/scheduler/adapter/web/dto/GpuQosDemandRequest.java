/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.scheduler.adapter.web.dto;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * GPU QoS demand 注册请求。
 *
 * <p>demand 只表达交互/批处理意图，不授予显存；显存仍由 GPU lease 约束。</p>
 *
 * @param taskId     业务任务 ID
 * @param runtimeType 运行时类型
 * @param qosClass   INTERACTIVE/BATCH
 * @param workerId   worker ID
 * @param nodeId     目标节点，可空
 * @param deviceIndex 目标设备序号，可空
 * @param pool       资源池/设备组，可空
 * @param priority   优先级 0-100，越大越优先
 * @param deadlineMs 业务 deadline（毫秒），可空
 * @param reason     需求原因
 * @param ttlSeconds 过期秒数
 */
@Schema(description = "GPU QoS demand 注册请求")
public record GpuQosDemandRequest(
        @Schema(description = "业务任务 ID") String taskId,
        @Schema(description = "运行时类型") String runtimeType,
        @Schema(description = "QoS 类型：INTERACTIVE/BATCH") String qosClass,
        @Schema(description = "worker ID") String workerId,
        @Schema(description = "目标节点；空=全局") String nodeId,
        @Schema(description = "目标 GPU 序号；空=节点/全局") Integer deviceIndex,
        @Schema(description = "GPU 资源池/设备组；空=不按池过滤") String pool,
        @Schema(description = "优先级 0-100，越大越优先") Integer priority,
        @Schema(description = "业务 deadline（毫秒）") Long deadlineMs,
        @Schema(description = "需求原因") String reason,
        @Schema(description = "TTL 秒") Integer ttlSeconds) {
}
