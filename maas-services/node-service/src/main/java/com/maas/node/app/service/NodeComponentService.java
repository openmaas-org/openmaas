/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.node.app.service;

import com.baomidou.mybatisplus.core.toolkit.IdWorker;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.maas.common.core.error.ErrorCode;
import com.maas.common.core.exception.BizException;
import com.maas.common.core.tenant.TenantContext;
import com.maas.common.runtime.ws.WsPayloads;
import com.maas.common.runtime.ws.WsRuntimeType;
import com.maas.node.adapter.ws.NodeSessionRegistry;
import com.maas.node.domain.entity.Node;
import com.maas.node.domain.entity.NodeComponent;
import com.maas.node.app.port.RegistryClient;
import com.maas.node.app.support.NodeArch;
import com.maas.node.domain.repository.NodeComponentRepository;
import com.maas.node.domain.repository.NodeComponentEventRepository;
import com.maas.node.domain.statemachine.ComponentStateMachine;
import com.maas.node.domain.vo.ComponentEvent;
import com.maas.node.adapter.web.dto.ComponentBatchResult;
import com.maas.node.adapter.web.dto.ComponentMetrics;
import com.maas.node.adapter.web.dto.ImagePreview;
import com.maas.node.adapter.web.dto.ContainerInspect;
import com.maas.node.adapter.web.dto.ExecResult;
import com.maas.node.app.support.ComponentEnvResolver;
import com.maas.node.app.support.ComponentListCache;
import com.maas.node.app.support.ContainerExecPolicy;
import com.maas.node.domain.repository.NodeRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.Map;
import java.util.List;

/**
 * 组件实例服务：部署、启停/重启/卸载/升级、状态回写。
 *
 * <p>分层：app。</p>
 */
@Service
public class NodeComponentService {

    private static final Logger log = LoggerFactory.getLogger(NodeComponentService.class);

    private final NodeComponentRepository componentRepository;
    private final NodeRepository nodeRepository;
    private final NodeCommandService commandService;
    private final NodeSessionRegistry sessionRegistry;
    private final ObjectMapper objectMapper;
    private final RegistryClient registryClient;
    private final NodeComponentEventRepository eventRepository;
    private final ContainerExecPolicy execPolicy;
    private final NodeMetricsService metricsService;
    private final NodeRegistryService nodeRegistryService;
    private final boolean buildkitEnabled;
    private final String buildkitSocketDir;
    private final String buildkitDataDir;
    private final String registryHost;
    private final String publicRegistryMirror;
    private final ComponentEnvResolver envResolver;
    private final long recoverCooldownMillis;
    /** 命令超时自动重启 agent 冷却：nodeId → 上次尝试时刻。 */
    private final java.util.Map<String, Long> lastRecoverAttempt = new java.util.concurrent.ConcurrentHashMap<>();
    private final String releaseTag;
    private final ComponentListCache listCache;
    /** 指标缓存：componentId → (指标, 时间戳)。 */
    private final java.util.Map<String, MetricsEntry> metricsCache = new java.util.concurrent.ConcurrentHashMap<>();
    private final java.util.Set<String> metricsRefreshing = java.util.concurrent.ConcurrentHashMap.newKeySet();
    private final java.util.concurrent.ExecutorService metricsExecutor =
            java.util.concurrent.Executors.newFixedThreadPool(2, r -> {
                Thread th = new Thread(r, "component-metrics");
                th.setDaemon(true);
                return th;
            });
    private static final long METRICS_TTL_MS = 5000L;
    /** 旧 wire 名 → 规范角色（历史组件展示/聚合）。 */
    private static final Map<String, String> ROLE_CANONICAL = Map.of(
            "scanner", "image-scanner",
            "clamd", "security-clamd",
            "provenance", "model-provenance",
            "inference-worker", "model-inference-worker");

    /** 规范角色 → 兼容的旧 wire 名（历史组件筛选）。 */
    private static final Map<String, List<String>> ROLE_ALIASES = Map.of(
            "image-scanner", List.of("image-scanner", "scanner"),
            "security-clamd", List.of("security-clamd", "clamd"),
            "model-provenance", List.of("model-provenance", "provenance"),
            "model-inference-worker", List.of("model-inference-worker", "inference-worker"));

    private record MetricsEntry(ComponentMetrics data, long at) {
    }

    public NodeComponentService(NodeComponentRepository componentRepository,
                                NodeRepository nodeRepository, NodeCommandService commandService,
                                NodeSessionRegistry sessionRegistry, ObjectMapper objectMapper,
                                RegistryClient registryClient,
                                NodeComponentEventRepository eventRepository, ContainerExecPolicy execPolicy,
                                NodeMetricsService metricsService,
                                NodeRegistryService nodeRegistryService,
                                ComponentEnvResolver envResolver,
                                @org.springframework.beans.factory.annotation.Value("${maas.release-tag:0.1.0}") String releaseTag,
                                @org.springframework.beans.factory.annotation.Value("${maas.node.recover-cooldown-seconds:300}") long recoverCooldownSeconds,
                                @org.springframework.beans.factory.annotation.Value("${maas.node.buildkit.enabled:true}") boolean buildkitEnabled,
                                @org.springframework.beans.factory.annotation.Value("${maas.node.buildkit.socket-dir:/run/maas-buildkit}") String buildkitSocketDir,
                                @org.springframework.beans.factory.annotation.Value("${maas.node.buildkit.data-dir:/var/lib/maas-buildkit}") String buildkitDataDir,
                                @org.springframework.beans.factory.annotation.Value("${maas.node.registry-host:}") String registryHost,
                                @org.springframework.beans.factory.annotation.Value("${maas.node.image-builder.public-registry-mirror:${MAAS_PUBLIC_REGISTRY_MIRROR:}}") String publicRegistryMirror,
                                ComponentListCache listCache) {
        this.componentRepository = componentRepository;
        this.nodeRepository = nodeRepository;
        this.commandService = commandService;
        this.sessionRegistry = sessionRegistry;
        this.objectMapper = objectMapper;
        this.registryClient = registryClient;
        this.eventRepository = eventRepository;
        this.execPolicy = execPolicy;
        this.metricsService = metricsService;
        this.nodeRegistryService = nodeRegistryService;
        this.envResolver = envResolver;
        this.recoverCooldownMillis = Math.max(30, recoverCooldownSeconds) * 1000L;
        this.buildkitEnabled = buildkitEnabled;
        this.buildkitSocketDir = buildkitSocketDir;
        this.buildkitDataDir = buildkitDataDir;
        this.registryHost = registryHost;
        this.publicRegistryMirror = publicRegistryMirror == null ? "" : publicRegistryMirror.trim();
        this.releaseTag = releaseTag;
        this.listCache = listCache;
    }

    /** 某节点组件列表。 */
    public List<NodeComponent> listByNode(String nodeId) {
        return componentRepository.listByNodeId(nodeId);
    }

    /** 全部组件（跨节点，内存缓存短 TTL）。 */
    public List<NodeComponent> listAll() {
        List<NodeComponent> cached = listCache.get();
        if (cached != null) {
            return cached;
        }
        List<NodeComponent> all = componentRepository.listAll();
        listCache.put(all);
        return all;
    }

    /** 旧角色名归一化。 */
    public static String canonicalRole(String role) {
        return role == null ? null : ROLE_CANONICAL.getOrDefault(role, role);
    }

    /** 分页查询组件（DB 级分页，不走缓存）。 */
    public com.maas.common.core.result.PageResult<NodeComponent> page(boolean includeRemoved,
                                                                     long page, long size) {
        return componentRepository.page(includeRemoved, page, size);
    }

    /** 带筛选的组件分页（全范围搜索/筛选）。 */
    public com.maas.common.core.result.PageResult<NodeComponent> page(
            boolean includeRemoved, String keyword, String role, String nodeId,
            String status, String kind, String archived, long page, long size) {
        List<String> roles = role == null || role.isBlank()
                ? List.of() : ROLE_ALIASES.getOrDefault(role.trim(), List.of(role.trim()));
        return componentRepository.page(includeRemoved, keyword, roles, nodeId, status, kind,
                archived, page, size);
    }

    /** 全局角色/状态聚合。 */
    public List<Map<String, Object>> roleStatusCounts(
            boolean includeRemoved, String keyword, String role, String nodeId,
            String status, String kind, String archived) {
        List<String> roles = role == null || role.isBlank()
                ? List.of() : ROLE_ALIASES.getOrDefault(role.trim(), List.of(role.trim()));
        return componentRepository.roleStatusCounts(includeRemoved, keyword, roles, nodeId,
                status, kind, archived);
    }

    /**
     * 部署组件：落库 pending 并下发 deploy 指令。
     *
     * @param nodeId 节点
     * @param cmd    部署参数
     * @return 组件实例
     */
    @Transactional
    public NodeComponent deploy(String nodeId, DeployCmd cmd) {
        listCache.bump();
        Node node = requireNode(nodeId);
        long tenantId = TenantContext.getTenantId();
        String componentId = IdWorker.getIdStr();
        NodeComponent component = new NodeComponent();
        component.setTenantId(tenantId);
        component.setComponentId(componentId);
        component.setNodeId(nodeId);
        component.setRole(cmd.role());
        component.setName(cmd.name());
        component.setStatus("pending");
        // 同名冲突预检（避免 agent 侧 409 留半成品）
        if (cmd.name() != null && !cmd.name().isBlank()) {
            boolean dup = componentRepository.listByNodeId(nodeId).stream()
                    .anyMatch(c -> cmd.name().equals(c.getName()) && !NodeComponent.STATUS_REMOVED.equals(c.getStatus()));
            if (dup) {
                throw new BizException(ErrorCode.INVALID_PARAM, "组件名已存在: " + cmd.name());
            }
        }
        String image = cmd.image() == null || cmd.image().isBlank() ? "maas/" + cmd.role() : cmd.image().trim();
        String tag = cmd.tag() == null || cmd.tag().isBlank() ? releaseTag : cmd.tag().trim();
        validateResources(node, cmd.resources());
        ensureArchSupported(node, image, tag);
        component.setImage(image);
        component.setTag(tag);
        component.setReplicas(cmd.replicas() == null ? 1 : cmd.replicas());
        component.setPortsJson(toJson(cmd.ports()));
        component.setResourcesJson(toJson(cmd.resources()));
        java.util.Map<String, String> resolvedEnv = new java.util.LinkedHashMap<>(
                envResolver.resolve(cmd.role(), node, cmd.env(), cmd.name()));
        java.util.List<String> volumes = new java.util.ArrayList<>(cmd.volumes() == null ? java.util.List.of() : cmd.volumes());
        // 成对接线（服务端权威，确保多架构构建能力一致）：
        //  - buildkit：特权 + unix socket（--addr/--root + HTTP registry 信任）+ 共享卷
        //  - image-builder：BUILDKIT_HOST 指向 buildkit 的 unix socket + 共享卷
        Pairing pair = pairing(cmd.role(), componentId, resolvedEnv, volumes);
        java.util.List<String> command = pair.command();
        volumes = new java.util.ArrayList<>(pair.volumes());
        component.setEnvJson(toJson(resolvedEnv));
        component.setLogLevel(cmd.logLevel());
        component.setVolumesJson(toJson(volumes));
        component.setRestartPolicy(cmd.restartPolicy());
        // 受控特权：仅 buildkit 角色允许 privileged（服务端白名单 + 审计）
        boolean privileged = Boolean.TRUE.equals(cmd.privileged()) || pair.privileged();
        if (privileged && !"buildkit".equalsIgnoreCase(cmd.role())) {
            throw new BizException(ErrorCode.INVALID_PARAM,
                    "仅 buildkit 角色允许特权容器（privileged）：" + cmd.role());
        }
        if (privileged) {
            log.warn("[NODE COMPONENT] privileged deploy role={} node={} name={}", cmd.role(), nodeId, cmd.name());
        }
        component.setPrivileged(privileged);
        componentRepository.save(component);

        WsPayloads.ComponentSpec spec = new WsPayloads.ComponentSpec(componentId,
                cmd.role(), cmd.name(), image, tag,
                component.getReplicas(), resolvedEnv, cmd.ports(), cmd.resources(), volumes,
                cmd.restartPolicy(), cmd.logLevel(), command, privileged);
        WsPayloads.NodeCmd payload = new WsPayloads.NodeCmd(IdWorker.getIdStr(), "deploy",
                componentId, spec, null, null, null, null, null, 300);
        commandService.recordAndSend(tenantId, nodeId, payload, null);
        eventRepository.append(tenantId, componentId, "deploy", cmd.role() + " " + image + ":" + tag, null, null);
        metricsService.recordAction("deploy");
        log.info("[NODE COMPONENT] deploy nodeId={} componentId={} role={} name={}",
                nodeId, componentId, cmd.role(), cmd.name());
        return component;
    }

    /**
     * 彻底删除组件（僵尸清理）：先尽力下发卸载，再物理删除记录。
     *
     * @param componentId 组件 ID
     */
    @Transactional
    public void remove(String componentId) {
        NodeComponent component = componentRepository.findByComponentId(componentId)
                .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "组件不存在"));
        if (component.getComponentId() != null && component.getComponentId().startsWith("platform:")
                && !java.util.Set.of(ComponentStateMachine.STOPPED, ComponentStateMachine.FAILED,
                ComponentStateMachine.UNKNOWN).contains(component.getStatus())) {
            throw new BizException(ErrorCode.INVALID_PARAM,
                    "预置组件运行中不可删除，请先停止后再清理记录");
        }
        listCache.bump();
        try {
            action(componentId, "uninstall", null, null);
        } catch (Exception ignored) {  // noqa: BLE001
            // 记录仍存在时也要允许清理
        }
        // 逻辑删除：置删除位（列表隐藏），同时抑制 EnsureJob 重建
        componentRepository.logicDelete(componentId);
        log.info("[NODE COMPONENT] removed componentId={}", componentId);
    }

    /**
     * 组件操作（start/stop/restart/uninstall/upgrade）。
     *
     * @param componentId 组件
     * @param command     指令
     * @param image       升级镜像（可空）
     * @param tag         升级标签（可空）
     */
    @Transactional
    public NodeComponent action(String componentId, String command, String image, String tag) {
        listCache.bump();
        NodeComponent component = componentRepository.findByComponentId(componentId)
                .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "组件不存在"));
        String nextStatus = ComponentStateMachine.next(command, component.getStatus());
        String fromStatus = component.getStatus();
        component.setStatus(nextStatus);
        if ("upgrade".equals(command)) {
            component.setPrevImage(component.getImage());
            component.setPrevTag(component.getTag());
        }
        if (image != null && !image.isBlank()) {
            component.setImage(image);
        }
        if (tag != null && !tag.isBlank()) {
            component.setTag(tag);
        }
        componentRepository.update(component);
        WsPayloads.NodeCmd payload = new WsPayloads.NodeCmd(IdWorker.getIdStr(), command,
                componentId, null, image, tag, null, null, null, 300);
        commandService.recordAndSend(component.getTenantId(), component.getNodeId(), payload, null);
        eventRepository.append(component.getTenantId(), componentId, command,
                fromStatus + " -> " + nextStatus, null, null);
        metricsService.recordAction(command);
        return component;
    }

    /** 部署前架构预检：镜像 manifest 需含节点架构（无法判定时放行）。 */
    private void ensureArchSupported(Node node, String image, String tag) {
        String arch = nodeArch(node);
        if (arch == null) {
            return;
        }
        String ref = (image.contains("/") && image.substring(image.lastIndexOf('/')).contains(":")) ? image : image + ":" + tag;
        RegistryClient.ManifestInfo info = registryClient.query(ref);
        if (!info.reachable() || info.platformDigests().isEmpty()) {
            return;
        }
        if (!NodeArch.supported(info.platformDigests().keySet(), arch)) {
            throw new BizException(ErrorCode.INVALID_PARAM,
                    "镜像 " + ref + " 缺少节点架构 linux/" + arch + "：请构建多架构镜像或改选节点");
        }
    }

    /** 校验资源预留不超过节点实际资源。 */
    private void validateResources(Node node, WsPayloads.ComponentResources resources) {
        if (resources == null) {
            return;
        }
        com.fasterxml.jackson.databind.JsonNode env;
        try {
            env = node.getEnvJson() == null || node.getEnvJson().isBlank()
                    ? objectMapper.createObjectNode() : objectMapper.readTree(node.getEnvJson());
        } catch (Exception ex) {  // noqa: BLE001
            return;
        }
        int cpuCores = env.path("cpuCores").asInt(0);
        long memTotal = env.path("memTotalBytes").asLong(0);
        int gpuTotal = env.path("gpus").isArray() ? env.path("gpus").size() : 0;
        if (resources.cpu() != null && cpuCores > 0 && resources.cpu() > cpuCores) {
            throw new BizException(ErrorCode.INVALID_PARAM,
                    "CPU 预留 " + resources.cpu() + " 核超过节点 " + cpuCores + " 核");
        }
        if (resources.memory() != null && memTotal > 0 && resources.memory() * 1024 * 1024 > memTotal) {
            throw new BizException(ErrorCode.INVALID_PARAM,
                    "内存预留 " + resources.memory() + "MiB 超过节点可用 " + (memTotal / 1024 / 1024) + "MiB");
        }
        if (resources.gpuCount() != null && resources.gpuCount() > 0) {
            if (gpuTotal <= 0) {
                throw new BizException(ErrorCode.INVALID_PARAM, "该节点无可用 GPU");
            }
            if (resources.gpuCount() > gpuTotal) {
                throw new BizException(ErrorCode.INVALID_PARAM,
                        "GPU 预留 " + resources.gpuCount() + " 张超过节点 " + gpuTotal + " 张");
            }
        }
    }

    /** 等待部署结果（轮询至终态或超时），返回最新组件。 */
    public NodeComponent awaitDeploy(String componentId, long timeoutMs) {
        long deadline = System.currentTimeMillis() + timeoutMs;
        NodeComponent latest = get(componentId);
        while (System.currentTimeMillis() < deadline) {
            latest = get(componentId);
            String st = latest.getStatus();
            if (ComponentStateMachine.RUNNING.equals(st) || ComponentStateMachine.FAILED.equals(st)
                    || ComponentStateMachine.STOPPED.equals(st) || ComponentStateMachine.REMOVED.equals(st)) {
                return latest;
            }
            try {
                Thread.sleep(1000L);
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                return latest;
            }
        }
        return latest;
    }

    private String nodeArch(Node node) {
        String json = node.getEnvJson();
        if (json == null || json.isBlank()) {
            return null;
        }
        try {
            return NodeArch.normalize(objectMapper.readTree(json).path("arch").asText(null));
        } catch (Exception ex) {  // noqa: BLE001
            return null;
        }
    }

    /** buildkit socket 目录（去尾斜杠）。 */
    private String socketDir() {
        String d = buildkitSocketDir == null || buildkitSocketDir.isBlank() ? "/run/maas-buildkit" : buildkitSocketDir;
        return d.endsWith("/") ? d.substring(0, d.length() - 1) : d;
    }

    /** buildkit 数据目录。 */
    private String dataDir() {
        String d = buildkitDataDir == null || buildkitDataDir.isBlank() ? "/var/lib/maas-buildkit" : buildkitDataDir;
        return d.endsWith("/") ? d.substring(0, d.length() - 1) : d;
    }

    /** 组件角色预设（默认镜像/环境/卷/资源）。 */
    public List<Preset> presets() {
        return List.of(
                new Preset("buildkit", "maas/buildkit", releaseTag,
                        Map.of(), List.of(), Map.of("cpu", 2, "memoryMib", 4096)),
                new Preset("image-builder", "maas/image-builder", releaseTag,
                        Map.of("MAAS_BUILDER_BACKEND", "docker-api", "MAAS_BUILDER_INSPECT", "true",
                                "MAAS_REGISTRY_URL", ""),
                        List.of("/var/run/docker.sock:/var/run/docker.sock"),
                        Map.of("cpu", 2, "memoryMib", 2048)),
                new Preset("model-puller", "maas/model-puller", releaseTag,
                        Map.of(), List.of(), Map.of("cpu", 2, "memoryMib", 4096)),
                new Preset("model-trainer", "maas/model-trainer", releaseTag,
                        Map.of(), List.of(), Map.of("cpu", 4, "memoryMib", 8192, "gpuCount", 1)),
                new Preset("model-ollama-worker", "maas/model-ollama-worker", releaseTag,
                        Map.of(), List.of(), Map.of("cpu", 4, "memoryMib", 8192)),
                new Preset("model-inference-worker", "maas/model-inference-worker", releaseTag,
                        Map.of(), List.of(), Map.of("cpu", 4, "memoryMib", 8192, "gpuCount", 1)),
                new Preset("model-compressor", "maas/model-compressor", releaseTag,
                        Map.of(), List.of(), Map.of("cpu", 2, "memoryMib", 4096)),
                new Preset("dataset-importer", "maas/dataset-importer", releaseTag,
                        Map.of(), List.of(), Map.of("cpu", 2, "memoryMib", 4096)));
    }

    /** 通知节点回收失效容器（exited/dead 超宽限）。 */
    public void prune(String nodeId) {
        listCache.bump();
        requireNode(nodeId);
        WsPayloads.NodeCmd payload = new WsPayloads.NodeCmd(IdWorker.getIdStr(), "prune",
                null, null, null, null, null, null, null, 300);
        commandService.recordAndSend(TenantContext.getTenantId(), nodeId, payload, null);
    }

    /** 清理预览：失败组件的在线/离线分布。 */
    public java.util.Map<String, Object> cleanupPreview() {
        int online = 0;
        int offline = 0;
        for (NodeComponent c : componentRepository.listAll()) {
            if (!"failed".equals(c.getStatus())) {
                continue;
            }
            Node node = nodeRepository.findByNodeId(c.getNodeId()).orElse(null);
            if (node != null && "online".equals(node.getStatus()) && !node.isDisabled()) {
                online++;
            } else {
                offline++;
            }
        }
        return Map.of("total", online + offline, "online", online, "offline", offline);
    }

    /** 按组件 ID 通知所属在线节点回收失效容器；离线节点跳过。 */
    public List<ComponentBatchResult> pruneComponents(List<String> componentIds) {
        listCache.bump();
        List<ComponentBatchResult> results = new java.util.ArrayList<>();
        Map<String, String> nodeOf = new java.util.LinkedHashMap<>();
        for (String id : componentIds == null ? List.<String>of() : componentIds) {
            NodeComponent c = componentRepository.findByComponentId(id).orElse(null);
            if (c == null) {
                results.add(new ComponentBatchResult(id, false, null, "组件不存在"));
                continue;
            }
            Node node = nodeRepository.findByNodeId(c.getNodeId()).orElse(null);
            if (node == null || !"online".equals(node.getStatus()) || node.isDisabled()) {
                results.add(new ComponentBatchResult(id, false, c.getStatus(), "节点离线，无法回收"));
                continue;
            }
            nodeOf.put(c.getNodeId(), c.getComponentId());
            results.add(new ComponentBatchResult(id, true, c.getStatus(), null));
        }
        for (String nodeId : nodeOf.keySet()) {
            WsPayloads.NodeCmd payload = new WsPayloads.NodeCmd(IdWorker.getIdStr(), "prune",
                    null, null, null, null, null, null, null, 300);
            commandService.recordAndSend(TenantContext.getTenantId(), nodeId, payload, null);
        }
        return results;
    }

    /** 清理失败组件：卸载并标记 stopping；返回数量。 */
    @Transactional
    public int cleanupFailed() {
        listCache.bump();
        int n = 0;
        for (NodeComponent c : componentRepository.listAll()) {
            if (!"failed".equals(c.getStatus())) {
                continue;
            }
            Node node = nodeRepository.findByNodeId(c.getNodeId()).orElse(null);
            if (node == null || !"online".equals(node.getStatus()) || node.isDisabled()) {
                // 离线节点无法执行卸载：直接清理历史记录，避免永久停留在 stopping。
                componentRepository.logicDelete(c.getComponentId());
                n++;
                continue;
            }
            c.setStatus("stopping");
            componentRepository.update(c);
            WsPayloads.NodeCmd payload = new WsPayloads.NodeCmd(IdWorker.getIdStr(), "uninstall",
                    c.getComponentId(), null, null, null, null, null, null, 300);
            commandService.recordAndSend(c.getTenantId(), c.getNodeId(), payload, null);
            n++;
        }
        return n;
    }

    /** 批量删除组件记录（作业清理/僵尸清理；预置组件拒绝）。 */
    public List<ComponentBatchResult> batchRemove(List<String> componentIds) {
        List<ComponentBatchResult> results = new java.util.ArrayList<>();
        for (String id : componentIds == null ? List.<String>of() : componentIds) {
            try {
                remove(id);
                results.add(new ComponentBatchResult(id, true, "removed", null));
            } catch (Exception ex) {
                results.add(new ComponentBatchResult(id, false, null, ex.getMessage()));
            }
        }
        return results;
    }

    /** 归档超过保留时间的终态/未知作业组件（仅逻辑隐藏，不删除训练任务记录）。 */
    @Transactional
    public int archiveExpiredJobs(int olderThanHours, int limit) {
        OffsetDateTime before = OffsetDateTime.now().minusHours(Math.max(1, olderThanHours));
        int count = 0;
        for (NodeComponent c : componentRepository.findExpiredJobs(before, Math.max(1, limit))) {
            if (c.isJob()) {
                c.setArchivedAt(OffsetDateTime.now());
                componentRepository.update(c);
                count++;
            }
        }
        if (count > 0) {
            listCache.bump();
            log.info("[NODE COMPONENT] archived expired jobs count={} olderThanHours={}",
                    count, olderThanHours);
        }
        return count;
    }

    /** 批量操作（逐组件经状态机校验与下发，返回各自结果）。 */
    public List<ComponentBatchResult> batch(String action, List<String> componentIds) {
        List<ComponentBatchResult> results = new java.util.ArrayList<>();
        for (String componentId : componentIds) {
            try {
                NodeComponent c = action(componentId, action, null, null);
                results.add(new ComponentBatchResult(componentId, true, c.getStatus(), null));
            } catch (BizException ex) {
                results.add(new ComponentBatchResult(componentId, false, null, ex.getMessage()));
            }
        }
        return results;
    }

    /** 组件实时指标（CPU/内存）：内存缓存 + 陈旧先返回、后台刷新。 */
    public ComponentMetrics metrics(String componentId) {
        MetricsEntry e = metricsCache.get(componentId);
        long now = System.currentTimeMillis();
        if (e != null) {
            if (now - e.at() > METRICS_TTL_MS) {
                refreshMetricsAsync(componentId);
            }
            return e.data();
        }
        ComponentMetrics m = fetchMetrics(componentId);
        metricsCache.put(componentId, new MetricsEntry(m, System.currentTimeMillis()));
        return m;
    }

    /** 后台刷新指标（去重）。 */
    private void refreshMetricsAsync(String componentId) {
        if (!metricsRefreshing.add(componentId)) {
            return;
        }
        metricsExecutor.submit(() -> {
            try {
                ComponentMetrics m = fetchMetrics(componentId);
                metricsCache.put(componentId, new MetricsEntry(m, System.currentTimeMillis()));
            } catch (Exception ignored) {  // noqa: BLE001
                // 后台刷新失败保留旧值
            } finally {
                metricsRefreshing.remove(componentId);
            }
        });
    }

    /** 实际获取指标（WS stats）。 */
    private ComponentMetrics fetchMetrics(String componentId) {
        NodeComponent component = get(componentId);
        String commandId = IdWorker.getIdStr();
        WsPayloads.NodeCmd payload = new WsPayloads.NodeCmd(commandId, "stats", componentId,
                null, null, null, null, null, null, 15);
        commandService.expectResult(commandId);
        boolean sent = commandService.recordAndSend(component.getTenantId(), component.getNodeId(), payload, null);
        if (!sent) {
            throw new BizException(ErrorCode.INVALID_PARAM, "节点离线，无法获取指标");
        }
        WsPayloads.NodeCmdResult result = commandService.awaitResult(commandId, 6000);
        if (result == null || !result.ok() || result.message() == null || result.message().isBlank()) {
            throw new BizException(ErrorCode.INVALID_PARAM, "指标获取失败");
        }
        try {
            var node = objectMapper.readTree(result.message());
            return new ComponentMetrics(node.path("cpuPercent").asDouble(0),
                    node.path("memUsedBytes").asLong(0), node.path("memLimitBytes").asLong(0),
                    node.path("memPercent").asDouble(0));
        } catch (Exception ex) {  // noqa: BLE001
            throw new BizException(ErrorCode.INVALID_PARAM, "指标解析失败");
        }
    }

    /** 镜像预览（digest/平台）。 */
    public ImagePreview previewImage(String image, String tag) {
        String last = image == null ? "" : image.substring(image.lastIndexOf('/') + 1);
        String ref = last.contains(":") ? image : image + ":" + (tag == null ? "" : tag);
        RegistryClient.ManifestInfo info = registryClient.query(ref);
        return new ImagePreview(ref, info.digest(), java.util.List.copyOf(info.platformDigests().keySet()),
                info.reachable());
    }

    /** 组件当前镜像在本地仓的可用版本（registry tags）。 */
    public ObjectNode imageVersions(String componentId) {
        NodeComponent c = get(componentId);
        String ref = c.getImage() == null ? "" : c.getImage().replaceFirst("^https?://", "");
        int slash = ref.indexOf('/');
        String host = slash > 0 ? ref.substring(0, slash) : "";
        String repo = slash > 0 ? ref.substring(slash + 1) : ref;
        java.util.Set<String> tags = host.isBlank() ? java.util.Set.of() : registryClient.listTags(host, repo);
        java.util.List<String> versions = new java.util.ArrayList<>(tags);
        versions.sort(java.util.Comparator.reverseOrder());
        if (c.getTag() != null && versions.remove(c.getTag())) {
            versions.add(0, c.getTag());
        }
        if (versions.isEmpty() && c.getTag() != null) {
            versions.add(c.getTag());
        }
        ObjectNode out = objectMapper.createObjectNode();
        out.put("image", c.getImage());
        out.put("current", c.getTag());
        var arr = out.putArray("versions");
        versions.forEach(arr::add);
        return out;
    }

    /** 回滚到上一版本镜像。 */
    @Transactional
    public NodeComponent rollback(String componentId) {
        listCache.bump();
        NodeComponent c = get(componentId);
        if (c.getPrevImage() == null || c.getPrevImage().isBlank()) {
            throw new BizException(ErrorCode.INVALID_PARAM, "无可回滚的上一版本");
        }
        String targetImage = c.getPrevImage();
        String targetTag = c.getPrevTag();
        return action(componentId, "upgrade", targetImage, targetTag);
    }

    /** 启动交互式 exec 会话，返回 {sessionId, shell}（shell 为空时由 agent 自动选择 bash→sh）。 */
    public ObjectNode execSessionStart(String componentId, String shell) {
        NodeComponent component = get(componentId);
        ObjectNode query = objectMapper.createObjectNode();
        if (shell != null && !shell.isBlank()) {
            query.put("cmd", shell);
        }
        return sendAgent(component, "exec_start", query, 15);
    }

    /** 轮询会话输出。 */
    public ObjectNode execSessionPoll(String componentId, String sessionId) {
        NodeComponent component = get(componentId);
        ObjectNode query = objectMapper.createObjectNode();
        query.put("session", sessionId);
        return sendAgent(component, "exec_poll", query, 10);
    }

    /** 写入会话输入。 */
    public boolean execSessionInput(String componentId, String sessionId, String data) {
        NodeComponent component = get(componentId);
        ObjectNode query = objectMapper.createObjectNode();
        query.put("session", sessionId);
        query.put("data", data);
        try {
            sendAgent(component, "exec_input", query, 10);
            return true;
        } catch (BizException ex) {
            return false;
        }
    }

    /** 调整会话 TTY 大小。 */
    public void execSessionResize(String componentId, String sessionId, int rows, int cols) {
        NodeComponent component = get(componentId);
        ObjectNode query = objectMapper.createObjectNode();
        query.put("session", sessionId);
        query.put("rows", rows);
        query.put("cols", cols);
        try {
            sendAgent(component, "exec_resize", query, 10);
        } catch (BizException ignored) {
            // 尽力而为
        }
    }

    /** 关闭会话。 */
    public void execSessionClose(String componentId, String sessionId) {
        NodeComponent component = get(componentId);
        ObjectNode query = objectMapper.createObjectNode();
        query.put("session", sessionId);
        try {
            sendAgent(component, "exec_close", query, 10);
        } catch (BizException ignored) {
            // 尽力而为
        }
    }

    /** 发送 agent 命令并解析返回 message JSON。 */
    private ObjectNode sendAgent(NodeComponent component, String command, ObjectNode query, int timeoutSeconds) {
        return sendAgent(component, command, query, timeoutSeconds, true);
    }

    /** 发送 agent 命令（persist=false 时不落库，用于文件分块等高频指令）；超时自动重试一次。 */
    private ObjectNode sendAgent(NodeComponent component, String command, ObjectNode query,
                                 int timeoutSeconds, boolean persist) {
        WsPayloads.NodeCmdResult result = null;
        for (int attempt = 0; attempt < 2 && result == null; attempt++) {
            String commandId = IdWorker.getIdStr();
            WsPayloads.NodeCmd payload = new WsPayloads.NodeCmd(commandId, command, component.getComponentId(),
                    null, null, null, null, null, query, timeoutSeconds);
            commandService.expectResult(commandId);
            boolean sent = persist
                    ? commandService.recordAndSend(component.getTenantId(), component.getNodeId(), payload, null)
                    : commandService.sendEphemeral(component.getTenantId(), component.getNodeId(), payload);
            if (!sent) {
                throw new BizException(ErrorCode.INVALID_PARAM, "节点离线");
            }
            result = commandService.awaitResult(commandId, (timeoutSeconds + 5) * 1000L);
            if (result == null && attempt == 0) {
                log.warn("[NODE CMD] retry command={} nodeId={}", command, component.getNodeId());
            }
        }
        if (result == null) {
            recoverAgent(component.getNodeId());
            throw new BizException(ErrorCode.INVALID_PARAM,
                    "节点无响应（命令超时，已尝试重启 Agent；请稍后重试）");
        }
        try {
            if (result.message() == null || result.message().isBlank()) {
                return objectMapper.createObjectNode();
            }
            return (ObjectNode) objectMapper.readTree(result.message());
        } catch (Exception ex) {  // noqa: BLE001
            return objectMapper.createObjectNode();
        }
    }

    /** 在容器内执行一次性命令（安全策略 + 审计）。 */
    public ExecResult exec(String componentId, String command, Integer timeoutSeconds, String actor) {
        NodeComponent component = get(componentId);
        int timeout = execPolicy.validate(command, timeoutSeconds);
        String commandId = IdWorker.getIdStr();
        ObjectNode query = objectMapper.createObjectNode();
        query.put("cmd", command);
        WsPayloads.NodeCmd payload = new WsPayloads.NodeCmd(commandId, "exec", componentId,
                null, null, null, null, null, query, timeout);
        commandService.expectResult(commandId);
        boolean sent = commandService.recordAndSend(component.getTenantId(), component.getNodeId(), payload, null);
        if (!sent) {
            throw new BizException(ErrorCode.INVALID_PARAM, "节点离线，无法执行命令");
        }
        WsPayloads.NodeCmdResult result = commandService.awaitResult(commandId, (timeout + 5) * 1000L);
        if (result == null) {
            throw new BizException(ErrorCode.INVALID_PARAM, "命令执行超时");
        }
        String stdout = "";
        String stderr = result.ok() ? "" : result.message();
        int exit = result.ok() ? 0 : -1;
        if (result.ok() && result.message() != null && !result.message().isBlank()) {
            try {
                var node = objectMapper.readTree(result.message());
                stdout = node.path("stdout").asText("");
                stderr = node.path("stderr").asText(stderr);
                exit = node.path("exitCode").asInt(0);
            } catch (Exception ignored) {
                stdout = result.message();
            }
        }
        eventRepository.append(component.getTenantId(), componentId, "exec", command,
                actor == null || actor.isBlank() ? "anonymous" : actor, "exit=" + exit);
        metricsService.recordExec(exit == 0);
        return new ExecResult(command, stdout, stderr, exit);
    }

    // ---------- 文件传输（浏览器 ↔ 容器，经 agent Docker Archive API） ----------

    /** 列出容器目录。 */
    public ObjectNode fileList(String componentId, String path) {
        execPolicy.validateFile(path == null || path.isBlank() ? "/" : path, null);
        NodeComponent component = get(componentId);
        ObjectNode query = objectMapper.createObjectNode();
        query.put("path", path == null || path.isBlank() ? "/" : path);
        return sendAgent(component, "file_list", query, 30, false);
    }

    /** 开启上传会话，返回会话 ID。 */
    public String fileUploadBegin(String componentId, String path, String name, Long size) {
        execPolicy.validateFile(path, size);
        NodeComponent component = get(componentId);
        String session = IdWorker.getIdStr();
        ObjectNode query = objectMapper.createObjectNode();
        query.put("session", session);
        query.put("path", path);
        query.put("name", name == null || name.isBlank() ? "file" : name);
        query.put("size", size == null ? 0 : size);
        sendAgent(component, "file_upload_begin", query, 30, false);
        return session;
    }

    /** 追加上传分块，返回 agent 侧累计字节数。 */
    public long fileUploadChunk(String componentId, String session, String data) {
        NodeComponent component = get(componentId);
        ObjectNode query = objectMapper.createObjectNode();
        query.put("session", session);
        query.put("data", data);
        return sendAgent(component, "file_upload_chunk", query, 60, false).path("received").asLong(0);
    }

    /** 结束上传（写入容器）并返回信息。 */
    public ObjectNode fileUploadEnd(String componentId, String session, String path, String actor) {
        NodeComponent component = get(componentId);
        ObjectNode query = objectMapper.createObjectNode();
        query.put("session", session);
        query.put("path", path);
        ObjectNode info = sendAgent(component, "file_upload_end", query, 300, false);
        eventRepository.append(component.getTenantId(), componentId, "file",
                "upload " + info.path("path").asText(path) + " " + info.path("bytes").asLong(0) + "B",
                actor == null || actor.isBlank() ? "anonymous" : actor, info.path("sha256").asText(""));
        metricsService.recordAction("file_upload");
        return info;
    }

    /** 取消上传。 */
    public void fileUploadCancel(String componentId, String session) {
        NodeComponent component = get(componentId);
        ObjectNode query = objectMapper.createObjectNode();
        query.put("session", session);
        try {
            sendAgent(component, "file_upload_cancel", query, 15, false);
        } catch (BizException ignored) {
            // 尽力而为
        }
    }

    /** 开启下载，返回含 session/name/size/sha256 的 JSON。 */
    public ObjectNode fileDownloadBegin(String componentId, String path) {
        execPolicy.validateFile(path, null);
        NodeComponent component = get(componentId);
        String session = IdWorker.getIdStr();
        ObjectNode query = objectMapper.createObjectNode();
        query.put("session", session);
        query.put("path", path);
        ObjectNode info = sendAgent(component, "file_download_begin", query, 300, false);
        info.put("session", session);
        return info;
    }

    /** 读取下载分块。 */
    public ObjectNode fileDownloadChunk(String componentId, String session, long offset, int size) {
        NodeComponent component = get(componentId);
        ObjectNode query = objectMapper.createObjectNode();
        query.put("session", session);
        query.put("offset", offset);
        query.put("size", size);
        return sendAgent(component, "file_download_chunk", query, 60, false);
    }

    /** 结束下载（清理临时文件）并审计。 */
    public void fileDownloadEnd(String componentId, String session, String name, long bytes, String actor) {
        NodeComponent component = get(componentId);
        ObjectNode query = objectMapper.createObjectNode();
        query.put("session", session);
        try {
            sendAgent(component, "file_download_end", query, 15, false);
        } catch (BizException ignored) {
            // 尽力而为
        }
        eventRepository.append(component.getTenantId(), componentId, "file",
                "download " + name + " " + bytes + "B",
                actor == null || actor.isBlank() ? "anonymous" : actor, null);
        metricsService.recordAction("file_download");
    }

    /** 容器实例检视（按需向节点获取并回填）。 */
    public ContainerInspect inspect(String componentId) {
        NodeComponent component = get(componentId);
        String commandId = IdWorker.getIdStr();
        WsPayloads.NodeCmd payload = new WsPayloads.NodeCmd(commandId, "inspect", componentId,
                null, null, null, null, null, null, 15);
        commandService.expectResult(commandId);
        boolean sent = commandService.recordAndSend(component.getTenantId(), component.getNodeId(), payload, null);
        if (!sent) {
            throw new BizException(ErrorCode.INVALID_PARAM, "节点离线，无法检视容器");
        }
        WsPayloads.NodeCmdResult result = commandService.awaitResult(commandId, 6000);
        if (result == null || !result.ok() || result.message() == null || result.message().isBlank()) {
            throw new BizException(ErrorCode.INVALID_PARAM, "容器检视失败");
        }
        try {
            var node = objectMapper.readTree(result.message());
            String startedAt = node.path("startedAt").asText(null);
            OffsetDateTime started = null;
            if (startedAt != null && !startedAt.isBlank()) {
                try {
                    started = OffsetDateTime.parse(startedAt);
                } catch (Exception ignored) {
                    started = null;
                }
            }
            String digest = node.path("imageDigest").asText(null);
            String platform = node.path("imagePlatform").asText(null);
            String restart = node.path("restartPolicy").asText(null);
            String health = node.path("health").asText(null);
            String containerId = node.path("containerId").asText(null);
            componentRepository.updateInstance(componentId, digest, platform, restart, started, health, containerId);
            return new ContainerInspect(node.path("status").asText(null), containerId, digest, platform, started,
                    restart, health);
        } catch (BizException ex) {
            throw ex;
        } catch (Exception ex) {  // noqa: BLE001
            throw new BizException(ErrorCode.INVALID_PARAM, "容器检视解析失败");
        }
    }

    /** 组件详情。 */
    public NodeComponent get(String componentId) {
        return componentRepository.findByComponentId(componentId)
                .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "组件不存在"));
    }

    /** 组件事件时间线。 */
    public List<ComponentEvent> events(String componentId) {
        get(componentId);
        return eventRepository.listByComponent(componentId);
    }

    /**
     * 获取组件日志（tail 或 search），同步等待节点返回（默认 5s）。
     *
     * @param componentId 组件
     * @param tail        行数（tail 模式）
     * @param keyword     关键字（非空则 search）
     * @param level       级别（search）
     * @param page        页码（search）
     * @param size        每页（search）
     * @return 日志行与总数
     */
    public LogResult logs(String componentId, Integer tail, String keyword, String level,
                          Integer page, Integer size) {
        NodeComponent component = componentRepository.findByComponentId(componentId)
                .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "组件不存在"));
        String commandId = com.baomidou.mybatisplus.core.toolkit.IdWorker.getIdStr();
        boolean search = (keyword != null && !keyword.isBlank()) || (level != null && !level.isBlank());
        ObjectNode query = null;
        Integer tailLines = null;
        if (search) {
            query = objectMapper.createObjectNode();
            query.put("keyword", keyword);
            query.put("level", level);
            query.put("page", page == null ? 1 : page);
            query.put("size", size == null ? 100 : size);
        } else {
            tailLines = tail == null ? 200 : tail;
        }
        WsPayloads.NodeCmd payload = new WsPayloads.NodeCmd(commandId, search ? "log_search" : "log_tail",
                componentId, null, null, null, null, tailLines, query, 30);
        var future = commandService.expectResult(commandId);
        boolean sent = commandService.recordAndSend(component.getTenantId(), component.getNodeId(),
                payload, null);
        if (!sent) {
            return new LogResult(List.of(), 0);
        }
        WsPayloads.NodeCmdResult result = commandService.awaitResult(commandId, 5000);
        if (result == null || result.logLines() == null || result.logLines().isEmpty()) {
            // 容器不存在/已退出时 Docker 无日志：回退一行状态摘要，避免前端“空白无解释”。
            java.util.List<String> head = new java.util.ArrayList<>();
            head.add("[status=" + component.getStatus()
                    + (component.getErrorMessage() == null || component.getErrorMessage().isBlank()
                    ? "" : " error=" + component.getErrorMessage())
                    + "] 无容器日志（容器可能不存在或已退出，可执行诊断/重试）");
            return new LogResult(head, result == null ? 0 : result.total());
        }
        return new LogResult(result.logLines(), result.total());
    }

    /**
     * 组件诊断：汇总 DB 元数据 + 节点侧容器实况（状态/退出码/OOM/挂载/特权 + 日志尾部）。
     *
     * @param componentId 组件
     * @param tail        附带日志行数（默认 120）
     * @return 诊断结果（含 container / containerError）
     */
    public java.util.Map<String, Object> diagnose(String componentId, Integer tail) {
        NodeComponent component = get(componentId);
        java.util.Map<String, Object> out = new java.util.LinkedHashMap<>();
        out.put("componentId", component.getComponentId());
        out.put("nodeId", component.getNodeId());
        out.put("role", component.getRole());
        out.put("name", component.getName());
        out.put("status", component.getStatus());
        out.put("image", component.getImage());
        out.put("tag", component.getTag());
        out.put("containerId", component.getContainerId());
        out.put("privileged", Boolean.TRUE.equals(component.getPrivileged()));
        out.put("errorMessage", component.getErrorMessage());
        out.put("volumes", readJson(component.getVolumesJson(), new TypeReference<java.util.List<String>>() { }));
        String commandId = com.baomidou.mybatisplus.core.toolkit.IdWorker.getIdStr();
        ObjectNode query = objectMapper.createObjectNode();
        query.put("tail", tail == null ? 120 : tail);
        WsPayloads.NodeCmd payload = new WsPayloads.NodeCmd(commandId, "diagnose",
                componentId, null, null, null, null, null, query, 30);
        commandService.expectResult(commandId);
        boolean sent = commandService.recordAndSend(component.getTenantId(), component.getNodeId(),
                payload, null);
        if (!sent) {
            out.put("containerError", "节点离线，无法获取容器诊断");
            return out;
        }
        WsPayloads.NodeCmdResult result = commandService.awaitResult(commandId, 6000);
        String message = result == null ? null : result.message();
        if (message == null) {
            out.put("containerError", "节点诊断超时或无结果");
        } else if (message.trim().startsWith("{")) {
            try {
                out.put("container", objectMapper.readValue(message,
                        new TypeReference<java.util.Map<String, Object>>() { }));
            } catch (Exception ex) {  // noqa: BLE001
                out.put("containerError", "诊断结果解析失败");
            }
        } else {
            out.put("containerError", message);
        }
        return out;
    }

    /**
     * 组件重试：按已落库规格重建容器（容器不存在则重建，存在则替换），用于自愈。
     *
     * @param componentId 组件
     * @return 更新后的组件（状态置 deploying）
     */
    @Transactional
    public NodeComponent retry(String componentId) {
        listCache.bump();
        NodeComponent component = get(componentId);
        if (!ComponentStateMachine.allowed("restart", component.getStatus())) {
            throw new BizException(ErrorCode.INVALID_PARAM,
                    "当前状态 " + component.getStatus() + " 不允许重试");
        }
        component.setStatus(ComponentStateMachine.DEPLOYING);
        component.setErrorMessage(null);
        componentRepository.update(component);
        WsPayloads.ComponentSpec spec = toSpec(component);
        WsPayloads.NodeCmd payload = new WsPayloads.NodeCmd(IdWorker.getIdStr(), "reconfigure",
                componentId, spec, null, null, null, null, null, 300);
        commandService.recordAndSend(component.getTenantId(), component.getNodeId(), payload, null);
        eventRepository.append(component.getTenantId(), componentId, "retry",
                "reconfigure " + component.getImage() + ":" + component.getTag(), "manual", null);
        metricsService.recordAction("retry");
        log.info("[NODE COMPONENT] retry componentId={} role={}", componentId, component.getRole());
        return component;
    }

    /** 由节点上报的 COMPONENT_STATUS 回写组件状态。 */
    @Transactional
    public void updateFromStatus(WsPayloads.ComponentStatus status) {
        listCache.bump();
        componentRepository.findByComponentId(status.componentId()).ifPresent(component -> {
            String from = component.getStatus();
            component.setStatus(status.status());
            if (from == null || !from.equals(status.status())) {
                eventRepository.append(component.getTenantId(), status.componentId(), "status",
                        from + " -> " + status.status(), "agent", status.errorMessage());
            }
            component.setContainerId(status.containerId());
            component.setErrorMessage(status.errorMessage());
            if ("running".equals(status.status())) {
                component.setDeployedAt(OffsetDateTime.now());
            }
            componentRepository.update(component);
        });
    }

    /**
     * 在线编辑组件配置并重建容器（重建保留镜像/端口/挂载，仅覆盖可编辑项）。
     *
     * @param componentId 组件
     * @param env         环境变量（null 表示不改）
     * @param resources   资源预留（null 表示不改）
     * @param logLevel    日志级别（null 表示不改）
     * @param actor       操作者
     * @return 更新后的组件
     */
    @Transactional
    public NodeComponent updateConfig(String componentId, java.util.Map<String, String> env,
                                      WsPayloads.ComponentResources resources, String logLevel, String actor) {
        listCache.bump();
        NodeComponent component = get(componentId);
        Node node = nodeRepository.findByNodeId(component.getNodeId())
                .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "节点不存在"));
        if (node.isDisabled()) {
            throw new BizException(ErrorCode.INVALID_PARAM, "节点已禁用");
        }
        if (!sessionRegistry.isOnline(component.getNodeId())) {
            throw new BizException(ErrorCode.INVALID_PARAM, "节点离线，无法在线编辑配置");
        }
        if (!ComponentStateMachine.allowed("restart", component.getStatus())) {
            throw new BizException(ErrorCode.INVALID_PARAM,
                    "当前状态 " + component.getStatus() + " 不允许编辑配置");
        }
        java.util.List<String> changed = new java.util.ArrayList<>();
        if (env != null) {
            // 合并语义：null 删除、掩码哨兵（******）保留原值、其余覆盖，避免把脱敏值写回。
            java.util.Map<String, String> merged = new java.util.LinkedHashMap<>();
            java.util.Map<String, String> existing = readJson(component.getEnvJson(), new TypeReference<>() { });
            if (existing != null) {
                existing.forEach((k, v) -> { if (v != null) merged.put(k, v); });
            }
            env.forEach((k, v) -> {
                if (k == null || k.isBlank()) {
                    return;
                }
                if (v == null) {
                    merged.remove(k);
                } else if (!"******".equals(v)) {
                    merged.put(k, v);
                }
            });
            component.setEnvJson(toJson(merged));
            changed.add("env");
        }
        if (resources != null) {
            component.setResourcesJson(toJson(resources));
            changed.add("resources");
        }
        if (logLevel != null && !logLevel.isBlank()) {
            component.setLogLevel(logLevel);
            changed.add("logLevel=" + logLevel);
        }
        if (changed.isEmpty()) {
            throw new BizException(ErrorCode.INVALID_PARAM, "没有可更新的配置项");
        }
        component.setStatus(ComponentStateMachine.DEPLOYING);
        componentRepository.update(component);

        WsPayloads.ComponentSpec spec = toSpec(component);
        WsPayloads.NodeCmd payload = new WsPayloads.NodeCmd(IdWorker.getIdStr(), "reconfigure",
                componentId, spec, null, null, null, null, null, 300);
        commandService.recordAndSend(component.getTenantId(), component.getNodeId(), payload, null);
        eventRepository.append(component.getTenantId(), componentId, "config",
                String.join(",", changed), actor == null || actor.isBlank() ? "anonymous" : actor, null);
        metricsService.recordAction("config");
        log.info("[NODE COMPONENT] reconfigure componentId={} changes={}", componentId, changed);
        return component;
    }

    /** 由已落库字段重建部署规格（用于配置变更重建容器）。 */
    private WsPayloads.ComponentSpec toSpec(NodeComponent c) {
        java.util.Map<String, String> env = readJson(c.getEnvJson(), new TypeReference<>() { });
        java.util.List<WsPayloads.ComponentPort> ports = readJson(c.getPortsJson(), new TypeReference<>() { });
        WsPayloads.ComponentResources resources = readJson(c.getResourcesJson(), new TypeReference<>() { });
        java.util.List<String> volumes = readJson(c.getVolumesJson(), new TypeReference<>() { });
        java.util.Map<String, String> envMap = env == null
                ? new java.util.LinkedHashMap<>() : new java.util.LinkedHashMap<>(env);
        java.util.List<String> vols = volumes == null
                ? new java.util.ArrayList<>() : new java.util.ArrayList<>(volumes);
        // 重建时同样重算成对接线（command 未入库，必须按角色确定性再生成）
        Pairing pair = pairing(c.getRole(), c.getComponentId(), envMap, vols);
        return new WsPayloads.ComponentSpec(c.getComponentId(),
                c.getRole(), c.getName(), c.getImage(), c.getTag(),
                c.getReplicas(), envMap, ports,
                resources, pair.volumes(), c.getRestartPolicy(), c.getLogLevel(), pair.command(),
                Boolean.TRUE.equals(c.getPrivileged()) || pair.privileged());
    }

    /**
     * 成对组件接线（服务端权威）：buildkit 特权 + unix socket；image-builder 复用该 socket。
     *
     * <p>buildkit data 目录按组件实例隔离（<data-dir>/<componentId>），避免旧实例/orphan
     * 占用 buildkitd.lock 导致新实例崩溃循环。</p>
     *
     * @param role        组件角色
     * @param instanceKey 组件实例键（componentId）
     * @param env         环境变量（就地追加）
     * @param volumes     挂载卷（基础值）
     * @return 接线结果（卷列表 / 覆盖 command / 是否特权）
     */
    private Pairing pairing(String role, String instanceKey, java.util.Map<String, String> env,
                            java.util.List<String> volumes) {
        if (!buildkitEnabled) {
            return new Pairing(volumes, null, false);
        }
        if ("buildkit".equalsIgnoreCase(role)) {
            String reg = registryHost == null ? "" : registryHost;
            // GC：保护构建缓存命中率（保留期 + 容量上限；经组件 env 覆盖，默认 14 天/60GB/100GB）
            String gcKeepDuration = env.getOrDefault("MAAS_BUILDKIT_GC_KEEP_DURATION", "336h");
            String gcKeepBytes = env.getOrDefault("MAAS_BUILDKIT_GC_KEEP_BYTES", "60GB");
            String gcMaxBytes = env.getOrDefault("MAAS_BUILDKIT_GC_MAX_BYTES", "100GB");
            String toml = "[registry.\"" + reg + "\"]\n  http = true\n  insecure = true\n"
                    + "[worker.oci]\n  gc = true\n"
                    + "  [[worker.oci.gcpolicy]]\n"
                    + "    keepDuration = \"" + gcKeepDuration + "\"\n"
                    + "    keepBytes = \"" + gcKeepBytes + "\"\n"
                    + "  [[worker.oci.gcpolicy]]\n"
                    + "    all = true\n"
                    + "    keepBytes = \"" + gcMaxBytes + "\"\n";
            String sh = "cat > /etc/buildkit/buildkitd.toml <<'BKEOF'\n" + toml + "BKEOF\n"
                    + "exec buildkitd --addr unix:///run/buildkit/buildkitd.sock --root /var/lib/buildkit "
                    + "--config /etc/buildkit/buildkitd.toml";
            env.put("MAAS_INSECURE_REGISTRIES", reg);
            String data = dataDir() + "/" + instanceDir(instanceKey);
            return new Pairing(java.util.List.of(socketDir() + ":/run/buildkit", data + ":/var/lib/buildkit"),
                    java.util.List.of("sh", "-c", sh), true);
        }
        if ("image-builder".equalsIgnoreCase(role)) {
            env.put("MAAS_BUILDER_BACKEND", "buildctl");
            env.put("BUILDKIT_HOST", "unix:///run/buildkit/buildkitd.sock");
            // 公网基础镜像代理：注入 image-builder，供构建时透明改写 docker.io（离线/代理友好）
            if (!publicRegistryMirror.isBlank()) {
                env.put("MAAS_PUBLIC_REGISTRY_MIRROR", publicRegistryMirror);
            }
            java.util.List<String> vols = new java.util.ArrayList<>(volumes);
            upsertVolume(vols, "/var/run/docker.sock", "/var/run/docker.sock");
            upsertVolume(vols, socketDir(), "/run/buildkit");
            return new Pairing(vols, null, false);
        }
        return new Pairing(volumes, null, false);
    }

    /** 组件实例目录名（安全字符，缺省 default）。 */
    private static String instanceDir(String instanceKey) {
        if (instanceKey == null || instanceKey.isBlank()) {
            return "default";
        }
        return instanceKey.replaceAll("[^A-Za-z0-9_.-]", "_");
    }

    /**
     * 按目标路径去重后写入卷挂载（自愈历史重复项）。
     *
     * @param volumes 卷列表（就地修改）
     * @param source  源（host 路径）
     * @param target  容器内目标路径
     */
    private static void upsertVolume(java.util.List<String> volumes, String source, String target) {
        volumes.removeIf(v -> v != null && v.endsWith(":" + target));
        volumes.add(source + ":" + target);
    }

    /** 成对接线结果：卷列表 / 覆盖 command / 是否特权。 */
    private record Pairing(java.util.List<String> volumes, java.util.List<String> command, boolean privileged) {
    }

    private <T> T readJson(String json, TypeReference<T> type) {
        if (json == null || json.isBlank()) {
            return null;
        }
        try {
            return objectMapper.readValue(json, type);
        } catch (Exception ex) {  // noqa: BLE001
            return null;
        }
    }

    /** 命令超时后按冷却自动重启 agent（避免重启风暴）。 */
    private void recoverAgent(String nodeId) {
        long now = System.currentTimeMillis();
        Long last = lastRecoverAttempt.get(nodeId);
        if (last != null && now - last < recoverCooldownMillis) {
            return;
        }
        lastRecoverAttempt.put(nodeId, now);
        try {
            nodeRegistryService.updateAgent(nodeId);
            metricsService.recordAction("agent_recover");
            log.warn("[NODE RECOVER] command timeout, triggered agent update nodeId={}", nodeId);
        } catch (Exception ex) {  // noqa: BLE001
            log.warn("[NODE RECOVER] trigger failed nodeId={}: {}", nodeId, ex.getMessage());
        }
    }

    private Node requireNode(String nodeId) {
        Node node = nodeRepository.findByNodeId(nodeId)
                .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "节点不存在"));
        if (node.isDisabled()) {
            throw new BizException(ErrorCode.INVALID_PARAM, "节点已禁用");
        }
        if (!sessionRegistry.isOnline(nodeId)) {
            throw new BizException(ErrorCode.INVALID_PARAM, "节点离线");
        }
        return node;
    }

    private String toJson(Object value) {
        if (value == null) {
            return null;
        }
        try {
            return objectMapper.writeValueAsString(value);
        } catch (Exception ex) {
            return null;
        }
    }

    /** 日志结果。 */
    /**
     * 组件角色预设。
     *
     * @param role       角色
     * @param image      默认镜像
     * @param tag        默认 tag
     * @param env        默认环境变量
     * @param volumes    默认卷
     * @param resources  默认资源
     */
    public record Preset(String role, String image, String tag, Map<String, String> env,
                         List<String> volumes, Map<String, Object> resources) {
    }

    public record LogResult(List<String> lines, Integer total) {
    }

    /** 部署命令。 */
    public record DeployCmd(String role, String name, String image, String tag, Integer replicas,
                            java.util.Map<String, String> env, List<WsPayloads.ComponentPort> ports,
                            WsPayloads.ComponentResources resources, List<String> volumes,
                            String restartPolicy, String logLevel, List<String> command, Boolean privileged) {
    }
}
