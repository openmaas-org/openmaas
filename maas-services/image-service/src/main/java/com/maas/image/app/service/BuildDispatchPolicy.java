/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.image.app.service;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * 镜像构建调度策略（纯函数，便于单测）。
 *
 * <p>语义（ADR-0010 补充）：<b>原生优先 + 仿真兜底</b>。</p>
 * <ol>
 *   <li>指定 nodeId 的任务仅该节点可领；</li>
 *   <li>架构匹配（原生）优先，且同架构下优先厂商匹配（如 nvidia 镜像优先 nvidia 节点）；</li>
 *   <li>当且仅当该任务的“原生节点不可用”（无在线&空闲的原生节点）时，才在
 *       {@code allowEmulated=true} 且轮询节点算力达阈值 {@code emulatedMinWeight} 时兜底派发；</li>
 *   <li>同一批次内按“算力匹配”（有 GPU 的节点优先领 GPU 镜像）+ 提交时间排序，避免饿死。</li>
 * </ol>
 *
 * <p>分层：app/service（无框架依赖）。</p>
 */
public final class BuildDispatchPolicy {

    private BuildDispatchPolicy() {
    }

    /** 待派发任务视图。 */
    public record Task(String id, String pinnedNodeId, String vendor,
                       List<String> platforms, OffsetDateTime createdAt) {

        /** 是否需要 GPU（非 cpu/none 厂商视为 GPU 镜像）。 */
        public boolean needsGpu() {
            if (vendor == null) {
                return false;
            }
            String v = vendor.toLowerCase(Locale.ROOT);
            return !(v.isBlank() || "cpu".equals(v) || "none".equals(v));
        }

        /** 该任务是否可由指定架构原生构建。 */
        public boolean archOk(String arch) {
            if (arch == null || arch.isBlank() || platforms == null || platforms.isEmpty()) {
                return false;
            }
            for (String p : platforms) {
                int idx = p.lastIndexOf('/');
                String a = idx >= 0 ? p.substring(idx + 1) : p;
                if (arch.equalsIgnoreCase(a)) {
                    return true;
                }
            }
            return false;
        }
    }

    /** 在线节点视图。 */
    public record NodeInfo(String nodeId, String vendor, String arch, long weight, boolean busy) {
    }

    /** 决策结果。 */
    public record Decision(String taskId, String reason) {
    }

    /**
     * 选择本轮应派给轮询节点的任务。
     *
     * @param pollerNodeId      轮询节点 ID
     * @param pollerVendor      轮询节点厂商（可空）
     * @param pollerArch        轮询节点架构（可空）
     * @param pollerGpu         轮询节点是否有加速器
     * @param pollerWeight      轮询节点算力权重
     * @param pending           待派发任务
     * @param online            在线节点（用于判定“原生是否可用”）
     * @param allowEmulated     是否允许仿真兜底
     * @param emulatedMinWeight 仿真兜底的最小算力权重
     * @return 命中的任务与原因；无则 empty
     */
    public static Optional<Decision> select(String pollerNodeId, String pollerVendor, String pollerArch,
                                            boolean pollerGpu, long pollerWeight,
                                            List<Task> pending, List<NodeInfo> online,
                                            boolean allowEmulated, long emulatedMinWeight) {
        if (pending == null || pending.isEmpty()) {
            return Optional.empty();
        }
        List<NodeInfo> nodes = online == null ? List.of() : online;
        Comparator<Task> order = order(pollerGpu);

        List<Task> nativePreferred = new ArrayList<>();
        List<Task> nativeCrossVendor = new ArrayList<>();
        List<Task> emulated = new ArrayList<>();

        for (Task t : pending) {
            if (t.pinnedNodeId() != null && !t.pinnedNodeId().isBlank()
                    && !t.pinnedNodeId().equals(pollerNodeId)) {
                continue;   // 指定了其它节点
            }
            if (t.archOk(pollerArch)) {
                if (vendorPreferred(t, pollerVendor)) {
                    nativePreferred.add(t);
                } else {
                    nativeCrossVendor.add(t);
                }
            } else {
                emulated.add(t);
            }
        }

        nativePreferred.sort(order);
        nativeCrossVendor.sort(order);
        emulated.sort(order);

        if (!nativePreferred.isEmpty()) {
            return Optional.of(new Decision(nativePreferred.get(0).id(), "native"));
        }
        if (!nativeCrossVendor.isEmpty()) {
            return Optional.of(new Decision(nativeCrossVendor.get(0).id(), "native-cross-vendor"));
        }
        if (!allowEmulated || pollerWeight < emulatedMinWeight) {
            return Optional.empty();
        }
        boolean archKnown = pollerArch != null && !pollerArch.isBlank();
        for (Task t : emulated) {
            boolean nativeAvailable = nodes.stream().anyMatch(n -> t.archOk(n.arch()) && !n.busy());
            if (!archKnown) {
                // 轮询节点未上报架构（旧版 builder）：无法判定原生，直接兜底以免构建停滞
                return Optional.of(new Decision(t.id(), "unknown-arch-fallback"));
            }
            if (!nativeAvailable) {
                return Optional.of(new Decision(t.id(), "emulated-fallback"));
            }
        }
        return Optional.empty();
    }

    /** 厂商优先：任务厂商为空/cpu/none 视为中性，任意节点均可原生构建。 */
    private static boolean vendorPreferred(Task t, String pollerVendor) {
        String v = normalizeVendor(t.vendor());
        if (v == null) {
            return true;
        }
        return v.equals(normalizeVendor(pollerVendor));
    }

    /** 归一化厂商别名（spec 可写 cuda-jetson/rocm/ascend 等）；中性厂商返回 null。 */
    private static String normalizeVendor(String vendor) {
        if (vendor == null || vendor.isBlank()) {
            return null;
        }
        String v = vendor.toLowerCase(Locale.ROOT);
        if ("cpu".equals(v) || "none".equals(v)) {
            return null;
        }
        if (v.startsWith("cuda") || "nvidia".equals(v)) {
            return "nvidia";
        }
        if ("rocm".equals(v)) {
            return "amd";
        }
        if (v.startsWith("asc") || "huawei".equals(v)) {
            return "huawei";
        }
        if ("xpu".equals(v)) {
            return "intel";
        }
        return v;
    }

    /** 排序：先按“算力匹配”（有 GPU 优先领 GPU 镜像，反之领 CPU 镜像），再按提交时间。 */
    private static Comparator<Task> order(boolean pollerGpu) {
        return Comparator
                .comparingInt((Task t) -> t.needsGpu() == pollerGpu ? 0 : 1)
                .thenComparing(t -> t.createdAt() == null ? OffsetDateTime.MIN : t.createdAt())
                .thenComparing(Task::id);
    }
}
