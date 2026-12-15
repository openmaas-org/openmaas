/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.image.app.service;

import com.maas.image.app.service.BuildDispatchPolicy.Decision;
import com.maas.image.app.service.BuildDispatchPolicy.NodeInfo;
import com.maas.image.app.service.BuildDispatchPolicy.Task;
import org.junit.jupiter.api.Test;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 构建调度策略单测：原生优先 + 仿真兜底 + 算力匹配。 */
class BuildDispatchPolicyTest {

    private static Task task(String id, String vendor, List<String> platforms) {
        return new Task(id, null, vendor, platforms, OffsetDateTime.parse("2026-01-01T00:00:00Z"));
    }

    @Test
    void nativeArchPreferredOverEmulated() {
        // 任务为 amd64；轮询节点是 arm64 → 不应领取（有在线空闲 amd64 原生节点时）
        Optional<Decision> d = BuildDispatchPolicy.select(
                "arm1", "amd", "arm64", false, 100,
                List.of(task("1", "cpu", List.of("linux/amd64"))),
                List.of(new NodeInfo("amd1", "amd", "amd64", 500, false)),
                true, 0);
        assertTrue(d.isEmpty(), "存在在线空闲原生节点时不应仿真兜底");
    }

    @Test
    void emulatedFallbackWhenNoNativeOnline() {
        // 无在线 amd64 原生节点 → arm64 节点仿真兜底
        Optional<Decision> d = BuildDispatchPolicy.select(
                "arm1", "nvidia", "arm64", true, 100,
                List.of(task("1", "cpu", List.of("linux/amd64"))),
                List.of(new NodeInfo("arm1", "nvidia", "arm64", 100, false)),
                true, 0);
        assertEquals("1", d.orElseThrow().taskId());
        assertEquals("emulated-fallback", d.orElseThrow().reason());
    }

    @Test
    void emulatedFallbackWhenNativeBusy() {
        // 原生 amd64 节点在线但忙 → 允许仿真兜底
        Optional<Decision> d = BuildDispatchPolicy.select(
                "arm1", "nvidia", "arm64", true, 100,
                List.of(task("1", "cpu", List.of("linux/amd64"))),
                List.of(new NodeInfo("amd1", "amd", "amd64", 500, true)),
                true, 0);
        assertEquals("1", d.orElseThrow().taskId());
    }

    @Test
    void emulatedDisabledWaitsForNative() {
        Optional<Decision> d = BuildDispatchPolicy.select(
                "arm1", "nvidia", "arm64", true, 100,
                List.of(task("1", "cpu", List.of("linux/amd64"))),
                List.of(),
                false, 0);
        assertTrue(d.isEmpty(), "关闭 allow-emulated 时应等待原生");
    }

    @Test
    void pinnedNodeOnlyServedToThatNode() {
        Task pinned = new Task("1", "amd1", "cpu", List.of("linux/amd64"),
                OffsetDateTime.parse("2026-01-01T00:00:00Z"));
        Optional<Decision> other = BuildDispatchPolicy.select(
                "amd2", "amd", "amd64", true, 100, List.of(pinned), List.of(), true, 0);
        assertTrue(other.isEmpty(), "固定其它节点的任务不应派发");
        Optional<Decision> owner = BuildDispatchPolicy.select(
                "amd1", "amd", "amd64", true, 100, List.of(pinned), List.of(), true, 0);
        assertEquals("1", owner.orElseThrow().taskId());
    }

    @Test
    void crossVendorGpuImageYieldsToNeutralImage() {
        // amd 节点：中性（cpu）镜像优先于跨厂商（nvidia）镜像，避免抢占他厂原生任务
        Task gpuImg = task("g", "nvidia", List.of("linux/amd64"));
        Task cpuImg = task("c", "cpu", List.of("linux/amd64"));
        Optional<Decision> d = BuildDispatchPolicy.select(
                "amd1", "amd", "amd64", true, 5000, List.of(cpuImg, gpuImg), List.of(), true, 0);
        assertEquals("c", d.orElseThrow().taskId());
    }

    @Test
    void vendorAliasNormalized() {
        // cuda-jetson 任务与 nvidia 节点视为同厂商 → 走原生优先（preferred）而非跨厂商
        Task jetsonImg = task("j", "cuda-jetson", List.of("linux/arm64"));
        Task cpuImg = task("c", "cpu", List.of("linux/arm64"));
        Optional<Decision> d = BuildDispatchPolicy.select(
                "jetson", "nvidia", "arm64", true, 100, List.of(cpuImg, jetsonImg), List.of(), true, 0);
        assertEquals("j", d.orElseThrow().taskId());
        assertEquals("native", d.orElseThrow().reason());
    }

    @Test
    void vendorMatchedGpuImagePreferred() {
        // nvidia 节点：本厂 GPU 镜像优先于中性镜像
        Task gpuImg = task("g", "nvidia", List.of("linux/amd64"));
        Task cpuImg = task("c", "cpu", List.of("linux/amd64"));
        Optional<Decision> d = BuildDispatchPolicy.select(
                "nv1", "nvidia", "amd64", true, 5000, List.of(cpuImg, gpuImg), List.of(), true, 0);
        assertEquals("g", d.orElseThrow().taskId());
    }

    @Test
    void multiArchAcceptedByBothArches() {
        Task multi = task("m", "cpu", List.of("linux/amd64", "linux/arm64"));
        assertEquals("m", BuildDispatchPolicy.select(
                "amd1", "amd", "amd64", true, 1, List.of(multi), List.of(), true, 0)
                .orElseThrow().taskId());
        assertEquals("m", BuildDispatchPolicy.select(
                "arm1", "nvidia", "arm64", true, 1, List.of(multi), List.of(), true, 0)
                .orElseThrow().taskId());
    }

    @Test
    void unknownArchFallsBackToAvoidStall() {
        // 旧版 builder 未上报架构：即使目录显示有在线原生节点，也应兜底派发（不阻塞）
        Optional<Decision> d = BuildDispatchPolicy.select(
                "old1", "amd", "", true, 100,
                List.of(task("1", "cpu", List.of("linux/amd64"))),
                List.of(new NodeInfo("amd1", "amd", "amd64", 500, false)),
                true, 0);
        assertEquals("1", d.orElseThrow().taskId());
        assertEquals("unknown-arch-fallback", d.orElseThrow().reason());
    }

    @Test
    void emulatedMinWeightGatesWeakNode() {
        Optional<Decision> weak = BuildDispatchPolicy.select(
                "weak", "cpu", "arm64", false, 10,
                List.of(task("1", "cpu", List.of("linux/amd64"))), List.of(), true, 1000);
        assertTrue(weak.isEmpty(), "低于算力阈值不应仿真兜底");
        Optional<Decision> strong = BuildDispatchPolicy.select(
                "strong", "cpu", "arm64", false, 5000,
                List.of(task("1", "cpu", List.of("linux/amd64"))), List.of(), true, 1000);
        assertEquals("1", strong.orElseThrow().taskId());
    }
}
