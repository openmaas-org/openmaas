/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.scheduler.adapter.web.dto;

import io.swagger.v3.oas.annotations.media.Schema;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

/**
 * GPU 资源视图 DTO 集合（M1 只读）。
 *
 * <p>分层：adapter/web。</p>
 */
public final class GpuResponses {

    private GpuResponses() {
    }

    /** 节点视图。 */
    @Schema(description = "GPU 节点")
    public record NodeView(
            @Schema(description = "节点 ID") String nodeId,
            @Schema(description = "主机名") String hostname,
            @Schema(description = "IP 地址") String ipAddress,
            @Schema(description = "卡列表") List<DeviceView> gpus) {
    }

    /** 物理卡视图。 */
    @Schema(description = "GPU 卡")
    public record DeviceView(
            @Schema(description = "卡序号") Integer deviceIndex,
            @Schema(description = "厂商") String vendor,
            @Schema(description = "架构") String arch,
            @Schema(description = "显存总量") Long vramTotalBytes,
            @Schema(description = "已用显存") Long vramUsedBytes,
            @Schema(description = "空闲显存") Long vramFreeBytes,
            @Schema(description = "利用率%") Integer utilPercent,
            @Schema(description = "温度℃") Integer tempC,
            @Schema(description = "功率W") Integer powerW,
            @Schema(description = "状态") String state,
            @Schema(description = "最近心跳") OffsetDateTime lastSeenAt,
            @Schema(description = "当前卡 GPU 活跃 PID") List<Long> pids,
            @Schema(description = "占用容器/任务快照") List<ContainerView> containers) {
    }

    /** 容器/任务占用视图。 */
    @Schema(description = "GPU 容器占用")
    public record ContainerView(
            @Schema(description = "容器名") String name,
            @Schema(description = "组件 ID") String componentId,
            @Schema(description = "任务 ID") String taskId,
            @Schema(description = "运行时类型") String runtimeType,
            @Schema(description = "占用显存") Long vramUsedBytes,
            @Schema(description = "GPU 活跃 PID") List<Long> pids) {
    }

    /** 单卡短窗指标摘要（卡片 sparkline）。 */
    public record MetricSummaryView(
            @Schema(description = "节点") String nodeId,
            @Schema(description = "卡序号") Integer deviceIndex,
            @Schema(description = "时间序列（与指标序列对齐）") List<OffsetDateTime> times,
            @Schema(description = "利用率序列，空值表示缺口") List<Double> utilization,
            @Schema(description = "显存利用率序列") List<Double> memoryUtilization,
            @Schema(description = "显存已用字节序列") List<Long> memoryUsed) {
    }

    /** 时序指标点（区间聚合）。 */
    @Schema(description = "GPU 时序指标点")
    public record MetricPoint(
            @Schema(description = "时间桶") OffsetDateTime time,
            @Schema(description = "平均利用率%") Double gpuUtilization,
            @Schema(description = "最大已用显存") Long memoryUsedBytes,
            @Schema(description = "平均显存利用率%") Double memoryUtilization,
            @Schema(description = "平均温度℃") Double temperatureCelsius,
            @Schema(description = "平均功率W") Double powerWatts,
            @Schema(description = "平均风扇%") Double fanSpeedPct) {
    }

    /** 任务分配视图。 */
    @Schema(description = "GPU 分配记录")
    public record AllocationView(
            @Schema(description = "分配 ID") Long id,
            @Schema(description = "运行时类型") String runtimeType,
            @Schema(description = "任务 ID") String taskId,
            @Schema(description = "节点") String nodeId,
            @Schema(description = "卡序号") List<Integer> deviceIndexes,
            @Schema(description = "容器名") String containerName,
            @Schema(description = "显存限额") Long vramRequestedBytes,
            @Schema(description = "已用显存") Long vramUsedBytes,
            @Schema(description = "优先级") String priority,
            @Schema(description = "状态") String status,
            @Schema(description = "占用进程 PID") List<Long> pids,
            @Schema(description = "空闲起始") OffsetDateTime idleSince,
            @Schema(description = "最近活跃") OffsetDateTime lastActiveAt,
            @Schema(description = "检查点") String checkpointUri,
            @Schema(description = "原因") String reason,
            @Schema(description = "创建时间") OffsetDateTime createdAt,
            @Schema(description = "释放时间") OffsetDateTime releasedAt) {
    }

    /** 调度事件视图。 */
    @Schema(description = "GPU 调度事件")
    public record EventView(
            @Schema(description = "事件 ID") Long id,
            @Schema(description = "事件类型") String type,
            @Schema(description = "生命周期阶段") String phase,
            @Schema(description = "租约 ID") Long leaseId,
            @Schema(description = "关联 ID") String correlationId,
            @Schema(description = "任务/端点 ID") String taskId,
            @Schema(description = "worker ID") String workerId,
            @Schema(description = "分配 ID") Long allocationId,
            @Schema(description = "节点") String nodeId,
            @Schema(description = "卡序号") Integer deviceIndex,
            @Schema(description = "操作者") String actor,
            @Schema(description = "原因") String reason,
            @Schema(description = "详情") Map<String, Object> detail,
            @Schema(description = "来源") String source,
            @Schema(description = "时间") OffsetDateTime createdAt,
            @Schema(description = "节点主机名") String nodeHostname) {
    }

    /** 聚合事件视图。 */
    @Schema(description = "按操作聚合的 GPU 调度事件")
    public record EventGroupView(
            @Schema(description = "主事件") EventView primary,
            @Schema(description = "同组原始事件") java.util.List<EventView> events,
            @Schema(description = "原始事件数") int count) {
    }

    /** GPU 租约/实际占用总览。 */
    @Schema(description = "GPU 租约/实际占用总览")
    public record UsageView(
            @Schema(description = "总显存") long totalBytes,
            @Schema(description = "实际已用显存") long actualUsedBytes,
            @Schema(description = "活跃租约预算") long leasedBytes,
            @Schema(description = "未纳管显存") long unmanagedBytes,
            @Schema(description = "按卡明细") List<DeviceUsageView> devices,
            @Schema(description = "未纳管进程/容器") List<UnmanagedView> unmanaged) {
    }

    /** 单卡租约/实际占用。 */
    @Schema(description = "单卡租约/实际占用")
    public record DeviceUsageView(
            @Schema(description = "节点") String nodeId,
            @Schema(description = "主机名") String hostname,
            @Schema(description = "卡序号") Integer deviceIndex,
            @Schema(description = "状态") String state,
            @Schema(description = "显存总量") long totalBytes,
            @Schema(description = "实际已用") long actualUsedBytes,
            @Schema(description = "租约预算") long leasedBytes,
            @Schema(description = "未纳管") long unmanagedBytes,
            @Schema(description = "管理员确认的设备基线") long allowanceBytes,
            @Schema(description = "活跃租约数") int activeLeaseCount) {
    }

    /** 未纳管进程/容器。 */
    @Schema(description = "未纳管进程/容器")
    public record UnmanagedView(
            @Schema(description = "节点") String nodeId,
            @Schema(description = "主机名") String hostname,
            @Schema(description = "卡序号") Integer deviceIndex,
            @Schema(description = "容器名") String containerName,
            @Schema(description = "组件 ID") String componentId,
            @Schema(description = "任务 ID") String taskId,
            @Schema(description = "运行时类型") String runtimeType,
            @Schema(description = "GPU 活跃 PID") List<Long> pids,
            @Schema(description = "占用显存") Long vramUsedBytes,
            @Schema(description = "原因：NO_LEASE / UNKNOWN_PID / NO_CONTAINER / KNOWN_RESIDENT") String reason,
            @Schema(description = "纳管状态：UNMANAGED / RESIDENT_UNLEASED") String managedStatus,
            @Schema(description = "已知驻留 worker") String knownWorker,
            @Schema(description = "建议动作") String suggestedAction) {
    }

    /** break-glass 窗口视图。 */
    @Schema(description = "GPU break-glass 窗口")
    public record BreakGlassView(
            @Schema(description = "窗口 ID") Long id,
            @Schema(description = "租户") Long tenantId,
            @Schema(description = "操作者") String actor,
            @Schema(description = "原因") String reason,
            @Schema(description = "静态预算 MiB") long budgetMb,
            @Schema(description = "已使用 MiB") long usedMb,
            @Schema(description = "过期时间") OffsetDateTime expiresAt,
            @Schema(description = "关闭时间") OffsetDateTime revokedAt,
            @Schema(description = "创建时间") OffsetDateTime createdAt,
            @Schema(description = "是否有效") boolean active) {
    }

    /** 策略视图。 */
    @Schema(description = "GPU 策略")
    public record PolicyView(
            @Schema(description = "策略 ID") Long id,
            @Schema(description = "租户 ID") Long tenantId,
            @Schema(description = "范围: global/runtime/endpoint") String scope,
            @Schema(description = "范围键") String scopeKey,
            @Schema(description = "空闲卸载阈值（秒）") Integer idleTtlSeconds,
            @Schema(description = "请求自动唤醒") Boolean wakeOnRequest,
            @Schema(description = "最大并发冷启动") Integer maxConcurrentWakeups,
            @Schema(description = "允许释放训练") Boolean unfreeTraining,
            @Schema(description = "更新时间") OffsetDateTime updatedAt) {
    }
    /** 可观测性总览：租约、事件与 worker 缓存计数。 */
    @Schema(description = "GPU 可观测性总览")
    public record ObservabilityView(
            @Schema(description = "窗口开始") OffsetDateTime from,
            @Schema(description = "窗口结束") OffsetDateTime to,
            @Schema(description = "租约统计") LeaseStats leases,
            @Schema(description = "缓存统计") CacheStats cache,
            @Schema(description = "窗口内空闲卸载") long idleUnloads,
            @Schema(description = "窗口内 guard 卸载") long guardUnloads,
            @Schema(description = "窗口内缓存淘汰") long cacheEvictions,
            @Schema(description = "窗口内 observedMb 偏差") long observedMismatches,
            @Schema(description = "worker 快照") List<WorkerStatsView> workers) {
    }

    /** 活跃租约状态计数。 */
    @Schema(description = "GPU 活跃租约统计")
    public record LeaseStats(
            @Schema(description = "排队") long queued,
            @Schema(description = "已预留") long reserved,
            @Schema(description = "运行中") long running,
            @Schema(description = "释放中") long releasing,
            @Schema(description = "孤儿") long orphaned,
            @Schema(description = "活跃总数") long total) {
    }

    /** 聚合缓存计数。 */
    @Schema(description = "共享缓存聚合统计")
    public record CacheStats(
            @Schema(description = "命中累计") long hits,
            @Schema(description = "未命中累计") long misses,
            @Schema(description = "淘汰累计") long evictions,
            @Schema(description = "命中率 0-1") double hitRate) {
    }

    /** 单 worker 快照。 */
    @Schema(description = "GPU worker 可观测性快照")
    public record WorkerStatsView(
            @Schema(description = "节点") String nodeId,
            @Schema(description = "worker") String workerId,
            @Schema(description = "驻留 endpoint") int residentEndpoints,
            @Schema(description = "缓存命中") long cacheHits,
            @Schema(description = "缓存未命中") long cacheMisses,
            @Schema(description = "缓存淘汰") long cacheEvictions,
            @Schema(description = "空闲卸载") long idleUnloads,
            @Schema(description = "guard 卸载") long guardUnloads,
            @Schema(description = "最近上报") OffsetDateTime updatedAt) {
    }

}
