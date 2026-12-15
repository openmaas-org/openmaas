/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.common.gpu;

import java.time.OffsetDateTime;

/**
 * GPU 租约视图。
 *
 * @param id 租约 ID
 * @param taskId 任务 ID
 * @param workerId worker ID
 * @param runtimeType 运行时类型
 * @param nodeId 节点 ID
 * @param deviceIndex 卡序号
 * @param requiredMb 预算（MiB）
 * @param priority 优先级
 * @param state 状态
 * @param fencingToken fencing token
 * @param expiresAt 过期时间
 * @param heartbeatAt 心跳时间
 * @param queuedAt 入队时间
 * @param maxWaitMs 最大排队等待毫秒
 * @param ttlSeconds 租约 TTL 秒
 * @param leaseType 租约类型：TASK / RESIDENCY
 * @param observedMb worker 上报的实际释放显存（MiB）
 * @param releaseBaselineMb 释放请求时设备已用显存（MiB）
 * @param releaseRequestedAt 释放请求时间
 * @param lastVerifiedAt 最近一次释放验证时间
 * @param orphanedAt 判定为孤儿租约的时间
 * @param ownerPid 归属进程 PID
 * @param containerId 归属容器 ID
 * @param createdAt 租约创建时间
 * @param releasedAt 租约结束时间，可空
 */
public record GpuLeaseResponse(
        Long id,
        String taskId,
        String workerId,
        String runtimeType,
        String nodeId,
        int deviceIndex,
        long requiredMb,
        int priority,
        String state,
        String fencingToken,
        OffsetDateTime expiresAt,
        OffsetDateTime heartbeatAt,
        OffsetDateTime queuedAt,
        long maxWaitMs,
        int ttlSeconds,
        String leaseType,
        boolean exclusive,
        Long observedMb,
        Long releaseBaselineMb,
        OffsetDateTime releaseRequestedAt,
        OffsetDateTime lastVerifiedAt,
        OffsetDateTime orphanedAt,
        Long ownerPid,
        String containerId,
        OffsetDateTime createdAt,
        OffsetDateTime releasedAt) {
}
