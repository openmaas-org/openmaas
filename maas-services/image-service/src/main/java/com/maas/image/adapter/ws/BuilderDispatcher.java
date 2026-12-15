/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.image.adapter.ws;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.maas.image.app.service.BuildTaskService;
import com.maas.image.domain.entity.BuildTask;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Map;

/** 构建任务派发：优先指定节点，否则任一在线 builder；失败留待 builder 轮询。 */
@Component
public class BuilderDispatcher {

    private static final Logger log = LoggerFactory.getLogger(BuilderDispatcher.class);

    private final BuilderSessionRegistry registry;
    private final BuildTaskService buildTaskService;
    private final ObjectMapper objectMapper;

    public BuilderDispatcher(BuilderSessionRegistry registry, BuildTaskService buildTaskService,
                             ObjectMapper objectMapper) {
        this.registry = registry;
        this.buildTaskService = buildTaskService;
        this.objectMapper = objectMapper;
    }

    /**
     * 派发任务到 builder（WS ASSIGN）。
     *
     * @param task 构建任务
     */
    /** 选择空闲的在线构建器（无空闲则返回 null，保持 pending）。 */
    private String idleOnline() {
        for (String node : registry.onlineNodes()) {
            if (registry.online(node) && !buildTaskService.isNodeBusy(node)) {
                return node;
            }
        }
        return null;
    }

    public void dispatch(BuildTask task) {
        String nodeId = task.getNodeId() != null && !task.getNodeId().isBlank()
                ? task.getNodeId() : idleOnline();
        if (nodeId == null || !registry.online(nodeId)) {
            log.info("[IMAGE DISPATCH] no idle online builder, keep pending buildId={}", task.getId());
            return;
        }
        // 串行守卫：目标节点已在构建则保持 pending，待其空闲后由轮询领取（避免并发冲掉 registry 缓存）
        if (buildTaskService.isNodeBusy(nodeId)) {
            log.info("[IMAGE DISPATCH] node={} busy, keep pending buildId={}", nodeId, task.getId());
            return;
        }
        try {
            Map<String, Object> msg = new LinkedHashMap<>();
            msg.put("type", "ASSIGN");
            msg.put("buildId", task.getId());
            msg.put("spec", objectMapper.readTree(task.getSpecJson()));
            if (registry.send(nodeId, objectMapper.writeValueAsString(msg))) {
                buildTaskService.markNodeAssigned(task.getId(), nodeId);
                log.info("[IMAGE DISPATCH] assigned buildId={} nodeId={}", task.getId(), nodeId);
            }
        } catch (Exception ex) {  // noqa: BLE001
            log.warn("[IMAGE DISPATCH] dispatch failed buildId={}: {}", task.getId(), ex.getMessage());
        }
    }
}
