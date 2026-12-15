/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.scheduler.app.service;

import com.baomidou.mybatisplus.core.toolkit.IdWorker;
import com.maas.common.core.error.ErrorCode;
import com.maas.common.core.exception.BizException;
import com.maas.common.core.tenant.TenantContext;
import com.maas.common.web.security.UserContext;
import com.maas.scheduler.adapter.web.dto.GpuResponses;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * GPU 租约/实际占用统计。
 *
 * <p>分层：app。只读聚合 {@code gpu_lease}、{@code gpu_device} 与容器快照，
 * 计算未纳管显存和进程；不自动终止进程。</p>
 */
@Service
public class GpuUsageService {

    private static final long MIB = 1024L * 1024L;

    private final JdbcTemplate jdbc;
    private final GpuQueryService query;

    public GpuUsageService(JdbcTemplate jdbc, GpuQueryService query) {
        this.jdbc = jdbc;
        this.query = query;
    }

    /**
     * 全量 GPU 使用概览。
     *
     * @return 租约/实际/未纳管统计
     */
    public GpuResponses.UsageView usage() {
        List<GpuResponses.NodeView> nodes = query.nodes();
        long tenantId = TenantContext.getTenantId();
        Map<String, List<LeaseInfo>> leases = loadLeases(tenantId);
        Map<String, Long> allowances = loadAllowances(tenantId);
        List<GpuResponses.DeviceUsageView> devices = new ArrayList<>();
        List<GpuResponses.UnmanagedView> unmanaged = new ArrayList<>();
        long total = 0;
        long used = 0;
        long leased = 0;
        long unmanagedBytes = 0;
        for (GpuResponses.NodeView node : nodes) {
            for (GpuResponses.DeviceView device : node.gpus()) {
                DeviceResult result = summarize(node, device, leases,
                        allowances.getOrDefault(key(node.nodeId(), device.deviceIndex()), 0L));
                devices.add(result.view());
                unmanaged.addAll(result.unmanaged());
                total += result.view().totalBytes();
                used += result.view().actualUsedBytes();
                leased += result.view().leasedBytes();
                unmanagedBytes += result.view().unmanagedBytes();
            }
        }
        unmanaged.sort(Comparator.comparing(GpuResponses.UnmanagedView::nodeId)
                .thenComparing(GpuResponses.UnmanagedView::deviceIndex)
                .thenComparing(item -> item.containerName() == null ? "" : item.containerName()));
        return new GpuResponses.UsageView(total, used, leased, unmanagedBytes, devices, unmanaged);
    }

    /**
     * 未纳管进程/容器列表。
     *
     * @return 未纳管项
     */
    public List<GpuResponses.UnmanagedView> unmanaged() {
        return usage().unmanaged();
    }

    /**
     * 服务端搜索未纳管项。
     *
     * @param q 搜索词；空=全部
     * @return 未纳管项
     */
    public List<GpuResponses.UnmanagedView> unmanaged(String q) {
        List<GpuResponses.UnmanagedView> rows = unmanaged();
        if (q == null || q.isBlank()) {
            return rows;
        }
        String needle = q.trim().toLowerCase();
        return rows.stream().filter(item -> String.join(" ",
                        item.nodeId(), item.containerName(), item.knownWorker(),
                        item.componentId(), item.taskId(), item.runtimeType(),
                        item.reason(), item.managedStatus(), item.pids().toString())
                .toLowerCase().contains(needle)).toList();
    }

    /** 汇总单卡租约、实际占用与未纳管项。 */
    private DeviceResult summarize(GpuResponses.NodeView node,
                                   GpuResponses.DeviceView device,
                                   Map<String, List<LeaseInfo>> leases,
                                   long allowanceBytes) {
        List<LeaseInfo> deviceLeases = leases.getOrDefault(
                key(node.nodeId(), device.deviceIndex()), List.of());
        long leasedBytes = deviceLeases.stream().mapToLong(LeaseInfo::requiredBytes).sum();
        long actualBytes = NumberSupport.value(device.vramUsedBytes());
        List<GpuResponses.UnmanagedView> items = unmanagedItems(node, device, deviceLeases);
        long knownResidentBytes = items.stream()
                .filter(item -> "RESIDENT_UNLEASED".equals(item.managedStatus()))
                .mapToLong(item -> NumberSupport.value(item.vramUsedBytes()))
                .sum();
        long unmanagedBytes = Math.max(0, actualBytes - leasedBytes - allowanceBytes - knownResidentBytes);
        if (items.isEmpty() && unmanagedBytes > 0) {
            items = List.of(new GpuResponses.UnmanagedView(
                    node.nodeId(), node.hostname(), device.deviceIndex(),
                    null, null, null, null, List.of(), unmanagedBytes, "NO_CONTAINER",
                    "UNMANAGED", null, "检查未关联进程"));
        }
        GpuResponses.DeviceUsageView view = new GpuResponses.DeviceUsageView(
                node.nodeId(), node.hostname(), device.deviceIndex(), device.state(),
                NumberSupport.value(device.vramTotalBytes()), actualBytes, leasedBytes,
                unmanagedBytes, allowanceBytes, deviceLeases.size());
        return new DeviceResult(view, items);
    }

    /** 找到容器/进程级的未纳管项。 */
    private List<GpuResponses.UnmanagedView> unmanagedItems(
            GpuResponses.NodeView node, GpuResponses.DeviceView device,
            List<LeaseInfo> leases) {
        List<GpuResponses.UnmanagedView> items = new ArrayList<>();
        Set<Long> coveredPids = new HashSet<>();
        for (GpuResponses.ContainerView container : device.containers()) {
            coveredPids.addAll(container.pids());
            if (!managed(container, leases)) {
                items.add(new GpuResponses.UnmanagedView(
                        node.nodeId(), node.hostname(), device.deviceIndex(),
                        container.name(), container.componentId(), container.taskId(),
                        container.runtimeType(), container.pids(), container.vramUsedBytes(),
                        knownResident(container) ? "KNOWN_RESIDENT" : "NO_LEASE",
                        knownResident(container) ? "RESIDENT_UNLEASED" : "UNMANAGED",
                        knownResident(container) ? container.name() : null,
                        knownResident(container)
                                ? "启用/检查 imagegen GPU lease 或确认驻留策略"
                                : "检查任务归属或补充租约"));
            }
        }
        for (Long pid : device.pids()) {
            if (!coveredPids.contains(pid)) {
                items.add(new GpuResponses.UnmanagedView(
                        node.nodeId(), node.hostname(), device.deviceIndex(),
                        null, null, null, null, List.of(pid), null, "UNKNOWN_PID",
                        "UNMANAGED", null, "确认进程来源或终止进程"));
            }
        }
        return items;
    }

    /** 是否为已知 imagegen 驻留但没有 lease 的过渡态。 */
    private static boolean knownResident(GpuResponses.ContainerView container) {
        String runtime = container.runtimeType() == null ? "" : container.runtimeType().toLowerCase();
        String name = container.name() == null ? "" : container.name().toLowerCase();
        return runtime.contains("imagegen") || name.contains("imagegen");
    }

    /** 容器是否已由活跃租约覆盖。 */
    private static boolean managed(GpuResponses.ContainerView container, List<LeaseInfo> leases) {
        for (LeaseInfo lease : leases) {
            if (container.taskId() != null && container.taskId().equals(lease.taskId())) {
                return true;
            }
            if (container.runtimeType() != null
                    && container.runtimeType().equals(lease.runtimeType())) {
                return true;
            }
            if (container.name() != null && container.name().equals(lease.workerId())) {
                return true;
            }
            if (container.name() != null && lease.runtimeType() != null
                    && container.name().contains(lease.runtimeType())) {
                return true;
            }
        }
        return false;
    }

    /**
     * 设置设备级未纳管基线；仅管理员确认的 iGPU/系统保留使用。
     *
     * @param nodeId 节点
     * @param deviceIndex 卡序号
     * @param allowanceMb 基线 MiB
     * @param reason 原因
     */
    public void setAllowance(String nodeId, int deviceIndex, long allowanceMb, String reason) {
        long tenantId = TenantContext.getTenantId();
        int updated = jdbc.update("""
                UPDATE gpu_device SET unmanaged_allowance_mb=?, updated_at=now()
                WHERE tenant_id=? AND node_id=? AND device_index=?
                """, Math.max(0, allowanceMb), tenantId, nodeId, deviceIndex);
        if (updated == 0) {
            throw new BizException(ErrorCode.NOT_FOUND, "GPU 卡不存在");
        }
        String actor = actor();
        try {
            jdbc.update("""
                    INSERT INTO gpu_event (id, tenant_id, type, node_id, device_index,
                                           actor, reason, detail_json, created_at)
                    VALUES (?, ?, 'device_allowance', ?, ?, ?, ?, ?::jsonb, now())
                    """, IdWorker.getId(), tenantId, nodeId, deviceIndex, actor,
                    truncate(reason, 128), "{\"allowanceMb\":" + Math.max(0, allowanceMb) + "}");
        } catch (Exception ignored) {  // noqa: BLE001 - 审计失败不回滚设置
            // 记录由调用方日志兜底
        }
    }

    /** 当前操作者。 */
    private static String actor() {
        UserContext ctx = UserContext.get();
        if (ctx == null) {
            return "api";
        }
        return ctx.getUsername() == null ? "user:" + ctx.getUserId() : ctx.getUsername();
    }

    private static String truncate(String value, int max) {
        if (value == null) {
            return null;
        }
        return value.length() <= max ? value : value.substring(0, max);
    }

    /** 查询设备级未纳管基线。 */
    private Map<String, Long> loadAllowances(long tenantId) {
        Map<String, Long> result = new HashMap<>();
        jdbc.query("""
                SELECT node_id, device_index, unmanaged_allowance_mb
                FROM gpu_device WHERE tenant_id=?
                """, rs -> {
            result.put(key(rs.getString("node_id"), rs.getInt("device_index")),
                    rs.getLong("unmanaged_allowance_mb") * MIB);
        }, tenantId);
        return result;
    }

    /** 查询当前活跃租约并按 node#device 分组。 */
    private Map<String, List<LeaseInfo>> loadLeases(long tenantId) {
        Map<String, List<LeaseInfo>> result = new HashMap<>();
        jdbc.query("""
                SELECT node_id, device_index, task_id, worker_id, runtime_type, required_mb
                FROM gpu_lease
                WHERE tenant_id=? AND state IN ('RESERVED','RUNNING') AND expires_at > now()
                """, rs -> {
            LeaseInfo lease = new LeaseInfo(rs.getString("task_id"), rs.getString("worker_id"),
                    rs.getString("runtime_type"), rs.getLong("required_mb") * MIB);
            result.computeIfAbsent(key(rs.getString("node_id"), rs.getInt("device_index")),
                    ignored -> new ArrayList<>()).add(lease);
        }, tenantId);
        return result;
    }

    /** 卡维度 key。 */
    private static String key(String nodeId, int deviceIndex) {
        return nodeId + "#" + deviceIndex;
    }

    /** 活跃租约信息。 */
    private record LeaseInfo(String taskId, String workerId, String runtimeType,
                             long requiredBytes) {
    }

    /** 单卡汇总结果。 */
    private record DeviceResult(GpuResponses.DeviceUsageView view,
                               List<GpuResponses.UnmanagedView> unmanaged) {
    }

    /** 空值转 0。 */
    private static final class NumberSupport {
        private NumberSupport() {
        }

        private static long value(Long value) {
            return value == null ? 0 : value;
        }
    }
}
