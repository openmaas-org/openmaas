/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.scheduler.adapter.web.dto;

import com.maas.common.gpu.GpuLeaseResponse;
import java.time.OffsetDateTime;

/**
 * GPU 租约展示视图：租约状态 + 预算 + 实际占用 + 设备占用。
 *
 * <p>实际租约占用来自 {@code gpu_allocation.vram_used_bytes}；设备占用来自
 * {@code gpu_device.vram_used_bytes}。两者含义不同，不互相替代。</p>
 *
 * @param id                租约 ID
 * @param taskId            任务 ID
 * @param workerId          worker ID
 * @param runtimeType       运行时类型
 * @param nodeId            节点
 * @param deviceIndex       GPU 序号
 * @param requiredMb        预算（MiB）
 * @param priority          优先级
 * @param state             内部状态
 * @param leaseType         租约类型
 * @param observedMb        释放时上报显存（MiB）
 * @param releaseBaselineMb 释放前设备基线（MiB）
 * @param expiresAt         过期时间
 * @param heartbeatAt       最近心跳
 * @param queuedAt          入队时间
 * @param releaseRequestedAt 释放请求时间
 * @param lastVerifiedAt    最近对账时间
 * @param orphanedAt        孤儿时间
 * @param ownerPid          归属 PID
 * @param containerId       归属容器 ID
 * @param actualMb          任务实际占用（MiB），未知为空
 * @param deviceUsedMb      设备实际占用（MiB）
 * @param deviceTotalMb     设备总显存（MiB）
 * @param createdAt         租约创建时间
 * @param taskContext       任务上下文，可空
 * @param nodeHostname      节点主机名，可空
 * @param leaseKind         租约语义类型：task/residency/worker_base
 * @param actualSource      实际占用来源：task_context/allocation/not_applicable/unreported
 * @param actualReportedAt  实际占用最近上报时间，可空
 * @param releasedAt        租约结束时间，可空
 */
public record GpuLeaseView(
        Long id,
        String taskId,
        String workerId,
        String runtimeType,
        String nodeId,
        int deviceIndex,
        long requiredMb,
        int priority,
        String state,
        String leaseType,
        Long observedMb,
        Long releaseBaselineMb,
        OffsetDateTime expiresAt,
        OffsetDateTime heartbeatAt,
        OffsetDateTime queuedAt,
        OffsetDateTime releaseRequestedAt,
        OffsetDateTime lastVerifiedAt,
        OffsetDateTime orphanedAt,
        Long ownerPid,
        String containerId,
        Long actualMb,
        Long deviceUsedMb,
        Long deviceTotalMb,
        OffsetDateTime createdAt,
        GpuTaskContext taskContext,
        String nodeHostname,
        String leaseKind,
        String actualSource,
        OffsetDateTime actualReportedAt,
        OffsetDateTime releasedAt) {

    private static final double MIB = 1024.0 * 1024.0;

    /**
     * 从基础租约构建展示视图。
     *
     * @param lease          基础租约
     * @param actualBytes    任务实际占用字节，未知为空
     * @param deviceUsedBytes 设备实际占用字节
     * @param deviceTotalBytes 设备总显存字节
     * @param hostname         节点主机名，可空
     * @return 展示视图
     */
    public static GpuLeaseView from(GpuLeaseResponse lease, Long actualBytes,
                                    Long deviceUsedBytes, Long deviceTotalBytes,
                                    String hostname) {
        String kind = leaseKind(lease.leaseType());
        String source = "worker_base".equals(kind)
                ? "not_applicable" : actualBytes == null ? "unreported" : "allocation";
        return new GpuLeaseView(lease.id(), lease.taskId(), lease.workerId(), lease.runtimeType(),
                lease.nodeId(), lease.deviceIndex(), lease.requiredMb(), lease.priority(), lease.state(),
                lease.leaseType(), lease.observedMb(), lease.releaseBaselineMb(), lease.expiresAt(),
                lease.heartbeatAt(), lease.queuedAt(), lease.releaseRequestedAt(), lease.lastVerifiedAt(),
                lease.orphanedAt(), lease.ownerPid(), lease.containerId(),
                toMb(actualBytes), toMb(deviceUsedBytes), toMb(deviceTotalBytes),
                lease.createdAt(), null, hostname, kind, source, null, lease.releasedAt());
    }

    /**
     * 附加任务上下文。
     *
     * @param context 任务上下文
     * @return 新视图
     */
    public GpuLeaseView withTaskContext(GpuTaskContext context) {
        boolean taskActual = context != null && context.actualVramMb() != null;
        return new GpuLeaseView(id, taskId, workerId, runtimeType, nodeId, deviceIndex,
                requiredMb, priority, state, leaseType, observedMb, releaseBaselineMb, expiresAt,
                heartbeatAt, queuedAt, releaseRequestedAt, lastVerifiedAt, orphanedAt, ownerPid,
                containerId, actualMb, deviceUsedMb, deviceTotalMb, createdAt, context,
                nodeHostname, leaseKind,
                taskActual ? "task_context" : actualSource,
                taskActual ? context.updatedAt() : actualReportedAt, releasedAt);
    }

    /** 租约类型映射为稳定语义。 */
    private static String leaseKind(String type) {
        if ("WORKER_BASE".equals(type)) return "worker_base";
        if ("RESIDENCY".equals(type)) return "residency";
        return "task";
    }

    /** 字节转 MiB；未知保持 null。 */
    private static Long toMb(Long bytes) {
        return bytes == null ? null : Math.round(bytes / MIB);
    }
}
