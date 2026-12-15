/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.serving.adapter.ws;

import com.maas.common.runtime.ws.WsPayloads;
import com.maas.common.runtime.ws.WsRuntimeType;
import com.maas.serving.domain.port.ImageGenWorkerCatalog;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 基于 WS 会话的 ImageGenWorker 能力目录与单任务槽位预留。
 *
 * <p>分层：adapter/ws。worker 单 GPU 单任务，因此一个节点同一时刻只预留一个槽位。</p>
 */
@Component
public class RuntimeImageGenWorkerCatalog implements ImageGenWorkerCatalog {

    private static final Logger log = LoggerFactory.getLogger(RuntimeImageGenWorkerCatalog.class);

    private final RuntimeSessionRegistry registry;
    private final long reservationMillis;
    private final Map<String, Long> reservedUntil = new ConcurrentHashMap<>();

    public RuntimeImageGenWorkerCatalog(
            RuntimeSessionRegistry registry,
            @Value("${maas.imagegen.dispatch.reservation-seconds:600}") int reservationSeconds) {
        this.registry = registry;
        this.reservationMillis = Math.max(30, reservationSeconds) * 1000L;
    }

    @Override
    public synchronized Optional<Worker> acquire(long tenantId, int width, int height,
                                                 boolean needsLora, String scheduler,
                                                 boolean needsCondition,
                                                 String preferredBaseDigest) {
        long now = System.currentTimeMillis();
        Optional<RuntimeSession> selected = registry.all().stream()
                .filter(session -> isImageGenWorker(session, tenantId))
                .filter(session -> !isReserved(session.getNodeId(), now))
                .filter(session -> supports(session, width, height, needsLora, scheduler,
                        needsCondition))
                .sorted(Comparator
                        .comparing((RuntimeSession s) ->
                                !hasLoadedBase(s, preferredBaseDigest))
                        .thenComparing(s -> !hasNodeHint(s.getNodeId())))
                .findFirst();
        selected.ifPresent(session -> {
            reservedUntil.put(session.getNodeId(), now + reservationMillis);
            log.info("[IMAGEGEN SLOT] reserved nodeId={} width={} height={} lora={} "
                            + "condition={} scheduler={}",
                    session.getNodeId(), width, height, needsLora, needsCondition, scheduler);
        });
        return selected.map(this::toWorker);
    }

    @Override
    public void release(String nodeId) {
        if (nodeId != null && reservedUntil.remove(nodeId) != null) {
            log.info("[IMAGEGEN SLOT] released nodeId={}", nodeId);
        }
    }

    @Override
    public void heartbeat(String nodeId) {
        if (nodeId == null) {
            return;
        }
        long now = System.currentTimeMillis();
        // NODE_STATUS 带在途 imagegen 任务时恢复/续期槽位。
        // serving 重启后内存 reservation 为空，必须靠 worker 心跳重建 busy 状态，
        // 否则调度器会把新任务派给仍在生成的 worker，导致 WORKER_REJECTED。
        reservedUntil.put(nodeId, now + reservationMillis);
    }

    @Override
    public List<Slot> list(long tenantId) {
        long now = System.currentTimeMillis();
        List<Slot> slots = new ArrayList<>();
        for (RuntimeSession session : registry.all()) {
            if (!isImageGenWorker(session, tenantId)) {
                continue;
            }
            WsPayloads.ImageGenCapabilities caps = imageGenCaps(session);
            slots.add(new Slot(session.getNodeId(), isReserved(session.getNodeId(), now),
                    caps == null || caps.maxResolution() == null ? 1024 : caps.maxResolution(),
                    caps == null ? null : caps.loadedBaseDigest(),
                    caps != null && Boolean.TRUE.equals(caps.imageConditioning()),
                    caps == null ? null : caps.loadedModelId(),
                    caps == null ? null : caps.loadedVramMb(),
                    caps == null ? null : caps.peakVramMb(),
                    caps == null ? null : caps.loadedAt(),
                    caps == null ? null : caps.lastUsedAt(),
                    caps == null ? null : caps.idleTtlSeconds()));
        }
        slots.sort(Comparator.comparing(Slot::nodeId));
        return slots;
    }

    @Override
    public boolean hasOnlineWorkers(long tenantId) {
        return registry.all().stream().anyMatch(session -> isImageGenWorker(session, tenantId));
    }

    @Override
    public boolean hasCompatibleWorker(long tenantId, int width, int height, boolean needsLora,
                                       String scheduler, boolean needsCondition) {
        return registry.all().stream()
                .filter(session -> isImageGenWorker(session, tenantId))
                .anyMatch(session -> supports(session, width, height, needsLora, scheduler,
                        needsCondition));
    }

    private boolean isImageGenWorker(RuntimeSession session, long tenantId) {
        return session.getRuntimeType() == WsRuntimeType.IMAGEGEN_WORKER
                && session.isAuthenticated()
                && (session.getTenantId() == 0 || session.getTenantId() == tenantId)
                && imageGenCaps(session) != null;
    }

    private boolean isReserved(String nodeId, long now) {
        Long until = reservedUntil.get(nodeId);
        if (until == null) {
            return false;
        }
        if (until <= now) {
            reservedUntil.remove(nodeId, until);
            return false;
        }
        return true;
    }

    private boolean supports(RuntimeSession session, int width, int height,
                             boolean needsLora, String scheduler, boolean needsCondition) {
        WsPayloads.ImageGenCapabilities caps = imageGenCaps(session);
        if (caps == null) {
            return false;
        }
        int max = caps.maxResolution() == null ? 1024 : caps.maxResolution();
        if (width > max || height > max) {
            return false;
        }
        if (needsLora && !Boolean.TRUE.equals(caps.lora())) {
            return false;
        }
        if (needsCondition && !Boolean.TRUE.equals(caps.imageConditioning())) {
            return false;
        }
        if (scheduler == null || scheduler.isBlank() || caps.schedulers() == null
                || caps.schedulers().isEmpty()) {
            return true;
        }
        return caps.schedulers().stream().anyMatch(s -> s.equalsIgnoreCase(scheduler.trim()));
    }

    private Worker toWorker(RuntimeSession session) {
        WsPayloads.ImageGenCapabilities caps = imageGenCaps(session);
        int max = caps == null || caps.maxResolution() == null ? 1024 : caps.maxResolution();
        boolean lora = caps != null && Boolean.TRUE.equals(caps.lora());
        List<String> schedulers = caps == null || caps.schedulers() == null
                ? List.of() : List.copyOf(caps.schedulers());
        return new Worker(session.getNodeId(), session.getBootId(), max, lora, schedulers,
                caps == null ? null : caps.loadedBaseDigest(),
                caps != null && Boolean.TRUE.equals(caps.imageConditioning()));
    }

    private static WsPayloads.ImageGenCapabilities imageGenCaps(RuntimeSession session) {
        WsPayloads.RuntimeCapabilities caps = session.getRuntimeCapabilities();
        return caps == null ? null : caps.imageGen();
    }

    private static boolean hasNodeHint(String nodeId) {
        return nodeId != null && nodeId.contains("imagegen-worker");
    }

    /** 判断 worker 当前是否已加载期望的 base digest。 */
    private static boolean hasLoadedBase(RuntimeSession session, String preferredDigest) {
        if (preferredDigest == null || preferredDigest.isBlank()) {
            return false;
        }
        WsPayloads.ImageGenCapabilities caps = imageGenCaps(session);
        return caps != null && preferredDigest.equals(caps.loadedBaseDigest());
    }
}
