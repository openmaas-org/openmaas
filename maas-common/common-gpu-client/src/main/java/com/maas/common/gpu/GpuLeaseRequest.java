/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.common.gpu;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Positive;

/**
 * GPU 租约申请。
 *
 * @param taskId 任务 ID
 * @param workerId worker ID
 * @param runtimeType 运行时类型
 * @param requiredMb 需要显存（MiB）
 * @param priority 优先级，数值越大越优先
 * @param ttlSeconds 租约有效期（秒）
 * @param maxWaitMs 最大排队等待毫秒；0=不排队
 * @param leaseType 租约类型：TASK / RESIDENCY；为空按 TASK
 * @param nodeId 目标节点；为空=由 scheduler 自动选择
 * @param exclusive 是否独占设备；true 时设备上不得有其他活跃租约
 */
public record GpuLeaseRequest(
        @NotBlank String taskId,
        @NotBlank String workerId,
        @NotBlank String runtimeType,
        @Positive long requiredMb,
        @Min(0) int priority,
        @Min(1) int ttlSeconds,
        @Min(0) long maxWaitMs,
        String leaseType,
        String nodeId,
        boolean exclusive) {
}
