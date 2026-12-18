/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.image.app.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.maas.common.core.error.ErrorCode;
import com.maas.common.core.exception.BizException;
import com.maas.common.core.result.PageResult;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.maas.common.core.tenant.TenantContext;
import com.maas.image.domain.entity.BuildTask;
import com.maas.image.domain.entity.ImageSpec;
import com.maas.image.app.port.RegistryClient;
import com.maas.image.app.support.ImageRegistryPublicUrl;
import com.maas.image.domain.repository.BuildTaskEventRepository;
import com.maas.image.domain.repository.BuildTaskRepository;
import com.maas.image.domain.repository.ImageArtifactRepository;
import com.maas.image.domain.repository.ImageDependencyRepository;
import com.maas.common.core.tenant.TenantContext;
import com.maas.image.domain.repository.ImageSpecRepository;
import com.maas.image.domain.vo.BuildEvent;
import com.maas.image.domain.vo.BuildPhase;
import com.maas.image.domain.vo.BuildEventView;
import com.maas.image.domain.vo.BuildStatus;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;

/** 构建任务服务：状态机 + 事件摄入。分层：app/service。 */
@Service
public class BuildTaskService {

    private static final Logger log = LoggerFactory.getLogger(BuildTaskService.class);
    private static final int DEFAULT_MAX_RETRIES = 3;

    private final BuildTaskRepository taskRepository;
    private final BuildTaskEventRepository eventRepository;
    private final ImageSpecRepository specRepository;
    private final ImageArtifactRepository artifactRepository;
    private final ObjectMapper objectMapper;
    private final ImageMetricsService metrics;
    private final ImageSbomIngestService sbomIngestService;
    private final ScannerService contentScanService;
    private final ImageInspectionService inspectionService;
    private final BuildTaskTransitionService transitionService;
    private final com.maas.image.app.support.BuildTtl buildTtl;
    private final com.maas.image.app.support.BuildRetryPolicy retryPolicy;
    private final com.maas.image.app.support.SpecHasher specHasher;
    private final com.maas.image.app.support.SpecDependencies specDependencies;
    private final com.maas.image.domain.repository.BaseImageRepository baseImageRepository;
    private final RegistryClient registryClient;

    /** 允许仿真（qemu）兜底构建：默认开；仅当“无在线空闲原生节点”时才降级派给非原生节点（原生优先）。 */
    @Value("${maas.image.build.allow-emulated:true}")
    private boolean allowEmulated;
    /** 仿真兜底的最小节点算力权重（默认 0=不限制）。 */
    @Value("${maas.image.build.emulated-min-weight:0}")
    private long emulatedMinWeight;
    private final com.maas.image.app.port.NodeCatalog nodeCatalog;
    private final ImageDispositionService dispositionService;
    private final ImageDependencyRepository dependencyRepository;
    private final String publicUrl;
    private final String registryHost;

    public BuildTaskService(BuildTaskRepository taskRepository,
                            BuildTaskEventRepository eventRepository,
                            ImageSpecRepository specRepository,
                            ImageArtifactRepository artifactRepository,
                            ObjectMapper objectMapper, ImageMetricsService metrics,
                            ImageSbomIngestService sbomIngestService, ScannerService contentScanService,
                            ImageInspectionService inspectionService,
                            BuildTaskTransitionService transitionService,
                            com.maas.image.app.support.BuildTtl buildTtl,
                            com.maas.image.app.support.BuildRetryPolicy retryPolicy,
                            com.maas.image.app.support.SpecHasher specHasher,
                            com.maas.image.app.support.SpecDependencies specDependencies,
                            com.maas.image.domain.repository.BaseImageRepository baseImageRepository,
                            RegistryClient registryClient,
                                      ImageDispositionService dispositionService,
                                      ImageDependencyRepository dependencyRepository,
                            com.maas.image.app.port.NodeCatalog nodeCatalog,
                            @org.springframework.beans.factory.annotation.Value("${maas.image.registry-public-url:}") String publicUrl,
                            @org.springframework.beans.factory.annotation.Value("${maas.image.registry-url:}") String registryUrl) {
        this.taskRepository = taskRepository;
        this.eventRepository = eventRepository;
        this.specRepository = specRepository;
        this.artifactRepository = artifactRepository;
        this.objectMapper = objectMapper;
        this.metrics = metrics;
        this.sbomIngestService = sbomIngestService;
        this.contentScanService = contentScanService;
        this.inspectionService = inspectionService;
        this.transitionService = transitionService;
        this.buildTtl = buildTtl;
        this.retryPolicy = retryPolicy;
        this.specHasher = specHasher;
        this.specDependencies = specDependencies;
        this.baseImageRepository = baseImageRepository;
        this.registryClient = registryClient;
        this.nodeCatalog = nodeCatalog;
        this.dispositionService = dispositionService;
        this.dependencyRepository = dependencyRepository;
        this.publicUrl = publicUrl == null ? "" : publicUrl;
        this.registryHost = hostOf(publicUrl == null || publicUrl.isBlank() ? registryUrl : publicUrl);
    }

    /** 去 tag（保留 host）：末段冒号后为 tag，且冒号在最后一个 '/' 之后。 */
    private static String stripTag(String ref) {
        if (ref == null) {
            return null;
        }
        int slash = ref.lastIndexOf('/');
        int colon = ref.lastIndexOf(':');
        return colon > slash ? ref.substring(0, colon) : ref;
    }

    /** 提取 tag（末段冒号后；无则 latest）。 */
    private static String tagOfRef(String ref) {
        if (ref == null) {
            return null;
        }
        int slash = ref.lastIndexOf('/');
        int colon = ref.lastIndexOf(':');
        return colon > slash ? ref.substring(colon + 1) : "latest";
    }

    /** 提取 host[:port]（去 scheme/路径）。 */
    private static String hostOf(String url) {
        if (url == null || url.isBlank()) {
            return "";
        }
        String s = url.replaceFirst("^https?://", "");
        int slash = s.indexOf('/');
        return slash > 0 ? s.substring(0, slash) : s;
    }

    /** 未显式指定产物仓库时，注入 private/<tenantId>/<app>（含本地 registry 主机）。 */
    private String withArtifactRepository(String specJson) {
        try {
            ObjectNode root = (ObjectNode) objectMapper.readTree(specJson);
            if (!root.path("spec").isObject()) {
                return specJson;
            }
            ObjectNode spec = (ObjectNode) root.path("spec");
            ObjectNode output = spec.withObject("/output");
            if (output.path("repository").asText("").isBlank()) {
                String name = root.path("metadata").path("name").asText("image");
                String app = name.toLowerCase(java.util.Locale.ROOT).replaceAll("[^a-z0-9-]", "-");
                long tenantId = TenantContext.getTenantId();
                String displayHost = ImageRegistryPublicUrl.resolve(publicUrl, registryHost);
                String repo = (displayHost.isBlank() ? "" : displayHost + "/") + "private/" + tenantId + "/" + app;
                output.put("repository", repo);
                if (output.path("tag").asText("").isBlank()) {
                    output.put("tag", "v0.0.0");
                }
            }
            return objectMapper.writeValueAsString(root);
        } catch (Exception ex) {  // noqa: BLE001
            log.warn("[IMAGE BUILD] inject artifact repository failed: {}", ex.getMessage());
            return specJson;
        }
    }

    /**
     * 提交构建（specId 或 specJson 二选一）。
     *
     * @param specId   规约 ID（可空）
     * @param specJson 规约 JSON（可空）
     * @param nodeId   指定 builder 节点（可空）
     * @return 构建任务
     */
    @Transactional
    public BuildTask create(Long specId, String specJson, String nodeId) {
        return create(specId, specJson, nodeId, "manual", "system");
    }

    /**
     * 创建构建任务（含来源/发起人）。
     *
     * @param specId   规约 ID（可空）
     * @param specJson 规约 JSON（可空）
     * @param nodeId   指定节点（可空）
     * @param source   触发来源：manual|ci|assistant|schedule
     * @param actor    发起人
     * @return 任务
     */
    public BuildTask create(Long specId, String specJson, String nodeId, String source, String actor) {
        return create(specId, specJson, nodeId, source, actor, false);
    }

    /**
     * 创建构建任务（可强制重建）。
     *
     * @param specId   规约 ID（可空）
     * @param specJson 规约 JSON（可空）
     * @param nodeId   指定节点（可空）
     * @param source   触发来源
     * @param actor    发起人
     * @param force    true=跳过幂等复用（镜像被外部清理后强制重建）
     * @return 任务
     */
    public BuildTask create(Long specId, String specJson, String nodeId, String source, String actor,
                            boolean force) {
        String resolved = specJson;
        if (specId != null) {
            ImageSpec spec = specRepository.findById(specId)
                    .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "规约不存在: " + specId));
            resolved = spec.getSpecJson();
        }
        if (resolved == null || resolved.isBlank()) {
            throw new BizException(ErrorCode.INVALID_PARAM, "需提供 specId 或 specJson");
        }
        resolved = pinLocalBaseDigest(withArtifactRepository(resolved));
        // F6 幂等：规范化 hash → 活动任务合并 / 已成功复用
        String specHash = specHasher.hash(resolved);
        if (force) {
            log.warn("[IMAGE BUILD] force rebuild（跳过幂等复用）repo/tag 由 spec 决定");
            specHash = null;   // 跳过幂等：镜像可能被外部清理（删 tag/清缓存）
        }
        if (specHash != null) {
            Long tenant = TenantContext.getTenantId();
            var active = taskRepository.findActiveBySpecHash(tenant, specHash);
            if (active.isPresent()) {
                log.info("[IMAGE BUILD] dedupe active task {} specHash={}", active.get().getId(), specHash);
                return active.get();
            }
            var succeeded = taskRepository.findLatestSucceededBySpecHash(tenant, specHash);
            if (succeeded.isPresent()) {
                log.info("[IMAGE BUILD] reuse succeeded task {} specHash={}", succeeded.get().getId(), specHash);
                return succeeded.get();
            }
        }
        BuildTask task = new BuildTask();
        task.setSpecId(specId);
        task.setSpecJson(resolved);
        task.setSpecHash(specHash);
        // F7 依赖解析与锁定
        com.maas.image.app.support.SpecDependencies.Deps deps = specDependencies.extract(resolved);
        // M2-a 构建闸门：基础镜像被处置策略阻断且未豁免 → 拒绝
        dispositionService.ensureBuildable(deps.repository());
        String reason = resolveReason(deps);
        task.setReason(reason);
        task.setOutputRepository(deps.outputRepository());
        task.setSource(normalizeSource(source));
        task.setActor(actor == null || actor.isBlank() ? "system" : actor);
        task.setStatus(BuildStatus.PENDING);
        task.setProgress(0);
        task.setNodeId(nodeId);
        task.setRetryCount(0);
        task.setMaxRetries(DEFAULT_MAX_RETRIES);
        task.setSubmittedAt(OffsetDateTime.now());
        BuildTask saved = taskRepository.save(task);
        java.util.List<String> digests = dependencyDigests(deps);
        if (!digests.isEmpty()) {
            taskRepository.setDependencyDigests(saved.getId(), toJsonArray(digests));
        }
        if (isCircular(resolved, deps)) {
            transitionService.transition(saved.getId(), BuildEvent.REJECT, "system",
                    "{\"reason\":\"circular_dependency\"}");
            return require(saved.getId());
        }
        return saved;
    }

    /** 来源归一化（未知归 manual）。 */
    private static String normalizeSource(String source) {
        if (source == null) {
            return "manual";
        }
        return switch (source.trim().toLowerCase()) {
            case "ci" -> "ci";
            case "assistant" -> "assistant";
            case "schedule" -> "schedule";
            default -> "manual";
        };
    }

    /** 依赖就绪判断：base 镜像本地可用 → ready，否则等待。 */
    private String resolveReason(com.maas.image.app.support.SpecDependencies.Deps deps) {
        if (deps == null || deps.repository() == null) {
            return "ready";
        }
        // 公网基础镜像不走本地可用性等待
        if ("public".equalsIgnoreCase(deps.origin())) {
            return "ready";
        }
        return baseImageRepository.findByRepository(deps.repository())
                .map(b -> b.localAvailable() ? "ready" : "waiting_for_dependency")
                .orElse("waiting_for_dependency");
    }

    /** 锁定依赖 digest（优先锁定摘要，其次当前摘要）。 */
    private java.util.List<String> dependencyDigests(com.maas.image.app.support.SpecDependencies.Deps deps) {
        java.util.List<String> out = new java.util.ArrayList<>();
        if (deps == null) {
            return out;
        }
        if (deps.digest() != null) {
            out.add(deps.digest());
        } else if (deps.repository() != null) {
            baseImageRepository.findByRepository(deps.repository()).ifPresent(b -> {
                String d = b.lockedDigest() != null ? b.lockedDigest() : b.digest();
                if (d != null) {
                    out.add(d);
                }
            });
        }
        return out;
    }

    private String toJsonArray(java.util.List<String> items) {
        try {
            return objectMapper.writeValueAsString(items);
        } catch (Exception ex) {  // noqa: BLE001
            return "[]";
        }
    }

    /** 显式 dependsOn 含自身名称视为环。 */
    private boolean isCircular(String specJson, com.maas.image.app.support.SpecDependencies.Deps deps) {
        if (deps == null || deps.dependsOn().isEmpty()) {
            return false;
        }
        try {
            String name = objectMapper.readTree(specJson).path("metadata").path("name").asText("");
            return !name.isBlank() && deps.dependsOn().contains(name);
        } catch (Exception ex) {  // noqa: BLE001
            return false;
        }
    }

    /**
     * 记录派发节点（不改状态）。
     *
     * @param id     构建 ID
     * @param nodeId 节点 ID
     */
    @Transactional
    public void markNodeAssigned(Long id, String nodeId) {
        markNodeAssigned(id, nodeId, null, null);
    }

    /**
     * 标记派发节点与构建器名称。
     *
     * @param id          构建任务
     * @param nodeId      builder 节点
     * @param builderName builder 实例名
     */
    @Transactional
    public void markNodeAssigned(Long id, String nodeId, String builderName) {
        markNodeAssigned(id, nodeId, builderName, null);
    }

    /**
     * 标记派发节点、构建器名称与主机。
     *
     * @param id          构建任务
     * @param nodeId      builder 节点
     * @param builderName builder 实例/容器名
     * @param builderHost builder 主机/节点名
     */
    @Transactional
    public void markNodeAssigned(Long id, String nodeId, String builderName, String builderHost) {
        BuildTask task = require(id);
        task.setNodeId(nodeId);
        if (builderName != null && !builderName.isBlank()) {
            task.setBuilderName(builderName);
        }
        if (builderHost != null && !builderHost.isBlank()) {
            task.setBuilderHost(builderHost);
        }
        taskRepository.update(task);
        if (builderName != null && !builderName.isBlank()) {
            String host = builderHost == null || builderHost.isBlank() ? nodeId : builderHost;
            eventRepository.append(id, "log",
                    "{\"level\":\"INFO\",\"message\":\"构建器: " + builderName + " @ " + host + "\"}");
        }
    }

    /** 可派发任务（排队中且 reason 就绪）。 */
    public java.util.List<BuildTask> dispatchable(int limit) {
        return taskRepository.listDispatchable(limit);
    }

    /**
     * 为轮询节点挑选可派发任务（**原生优先**）：
     * 1) 任务指定了 nodeId → 仅该节点可领取；
     * 2) 未指定 → 若镜像声明了 vendor/arch，则仅匹配的原生节点可领取；
     * 3) 关闭 allow-emulated 时，不匹配的节点（如需 qemu 模拟）跳过，等原生节点；
     *    开启后允许回退到任意节点（可能 qemu，性能差）。
     *
     * @param nodeId        轮询节点（可空）
     * @param vendor        轮询节点厂商（可空；未知则不做 vendor 限制）
     * @param arch          轮询节点架构（amd64/arm64，可空）
     * @return 命中的单个任务；无则空列表
     */
    public java.util.List<BuildTask> dispatchableFor(String nodeId) {
        java.util.List<BuildTask> pending = taskRepository.listDispatchable(50);
        if (pending.isEmpty()) {
            return java.util.List.of();
        }
        // 串行守卫：同一 builder 同时只跑一个构建（并发会导致 registry 缓存 import/export 竞争 → 缓存全部失效）
        if (isNodeBusy(nodeId)) {
            log.info("[IMAGE DISPATCH] skip: node={} busy（同 builder 串行守卫，保持 pending）", nodeId);
            return java.util.List.of();
        }
        // 节点能力唯一事实源 = node-agent 上报的 capability（经 node-service）；image-service 只按 nodeId 查目录
        java.util.List<BuildDispatchPolicy.NodeInfo> online = nodeCatalog.onlineNodes();
        if (online == null) {
            online = java.util.List.of();
        }
        java.util.Set<String> busy = taskRepository.findByStatus(BuildStatus.RUNNING).stream()
                .map(BuildTask::getNodeId)
                .filter(n -> n != null && !n.isBlank())
                .collect(java.util.stream.Collectors.toSet());
        java.util.List<BuildDispatchPolicy.NodeInfo> nodes = online.stream()
                .map(n -> new BuildDispatchPolicy.NodeInfo(
                        n.nodeId(), n.vendor(), n.arch(), n.weight(), busy.contains(n.nodeId())))
                .toList();
        // 轮询节点的 vendor/arch/算力：从目录按 nodeId 解析（不信任请求参数，避免双事实源）
        BuildDispatchPolicy.NodeInfo poller = nodes.stream()
                .filter(n -> n.nodeId().equals(nodeId)).findFirst().orElse(null);
        String vendor = poller == null ? null : poller.vendor();
        String arch = poller == null ? null : poller.arch();
        boolean pollerGpu = vendor != null && !vendor.isBlank()
                && !"cpu".equalsIgnoreCase(vendor) && !"none".equalsIgnoreCase(vendor);
        long pollerWeight = poller == null ? 0L : poller.weight();

        java.util.List<BuildDispatchPolicy.Task> tasks = new java.util.ArrayList<>();
        java.util.Map<String, BuildTask> byId = new java.util.HashMap<>();
        for (BuildTask t : pending) {
            BuildDispatchPolicy.Task vt = toDispatchTask(t);
            tasks.add(vt);
            byId.put(vt.id(), t);
        }
        java.util.Optional<BuildDispatchPolicy.Decision> decision = BuildDispatchPolicy.select(
                nodeId, vendor, arch, pollerGpu, pollerWeight, tasks, nodes, allowEmulated, emulatedMinWeight);
        if (decision.isEmpty()) {
            return java.util.List.of();
        }
        log.info("[IMAGE DISPATCH] task={} node={} vendor={} arch={} -> {}",
                decision.get().taskId(), nodeId, vendor, arch, decision.get().reason());
        return java.util.List.of(byId.get(decision.get().taskId()));
    }

    /**
     * 节点是否正在构建（存在 RUNNING 任务）。
     *
     * @param nodeId 节点 ID
     * @return 忙碌返回 true
     */
    public boolean isNodeBusy(String nodeId) {
        if (nodeId == null || nodeId.isBlank()) {
            return false;
        }
        return taskRepository.findByStatus(BuildStatus.RUNNING).stream()
                .anyMatch(t -> nodeId.equals(t.getNodeId()));
    }

    /** BuildTask → 调度视图（解析 spec 的 vendor/platforms/固定 nodeId）。 */
    private BuildDispatchPolicy.Task toDispatchTask(BuildTask t) {
        String specVendor = null;
        java.util.List<String> platforms = java.util.List.of();
        String pinned = t.getNodeId();
        try {
            JsonNode inner = objectMapper.readTree(t.getSpecJson()).path("spec");
            String v = inner.path("vendor").asText(null);
            specVendor = v == null || v.isBlank() ? null : v;
            JsonNode pf = inner.path("platforms");
            if (pf.isArray()) {
                java.util.List<String> list = new java.util.ArrayList<>();
                pf.forEach(p -> list.add(p.asText("")));
                platforms = list;
            }
        } catch (Exception ex) {  // noqa: BLE001 - 解析失败则视为不限制
            log.warn("[IMAGE DISPATCH] spec parse failed task={}: {}", t.getId(), ex.getMessage());
        }
        return new BuildDispatchPolicy.Task(String.valueOf(t.getId()), pinned, specVendor,
                platforms, t.getCreatedAt());
    }

    /** 详情。 */
    public BuildTask get(Long id) {
        return require(id);
    }

    /** 分页。 */
    public PageResult<BuildTask> page(BuildStatus status, long page, long size) {
        return taskRepository.page(status, page, size);
    }

    /** 扩展分页（多状态/关键词/时间/排序）。 */
    public PageResult<BuildTask> page(java.util.List<BuildStatus> statuses, String keyword,
                                      java.time.OffsetDateTime from, java.time.OffsetDateTime to,
                                      String sort, long page, long size) {
        return taskRepository.page(statuses, keyword, from, to, sort, page, size);
    }

    /** 各状态计数。 */
    public java.util.Map<String, Long> statusCounts() {
        return taskRepository.countByStatus();
    }

    /** 批量取消（仅非终态；逐条经状态机，返回逐项结果）。 */
    @Transactional
    public java.util.List<java.util.Map<String, Object>> cancelBatch(java.util.List<Long> ids) {
        java.util.List<java.util.Map<String, Object>> out = new java.util.ArrayList<>();
        if (ids == null) {
            return out;
        }
        for (Long id : ids) {
            java.util.Map<String, Object> r = new java.util.LinkedHashMap<>();
            r.put("id", id);
            try {
                BuildTask t = require(id);
                if (t.isTerminal()) {
                    r.put("result", "skipped");
                    r.put("reason", "terminal");
                } else {
                    cancel(id);
                    r.put("result", "cancelled");
                }
            } catch (Exception ex) {  // noqa: BLE001
                r.put("result", "error");
                r.put("reason", ex.getMessage());
            }
            out.add(r);
        }
        return out;
    }

    /** 取消。 */
    @Transactional
    public BuildTask cancel(Long id) {
        BuildTask task = require(id);
        if (task.isTerminal()) {
            throw new BizException(ErrorCode.TRAINING_JOB_TERMINAL, "任务已结束，无法取消");
        }
        return transitionService.transition(id, BuildEvent.CANCEL, "user", null);
    }

    /** 重试。 */
    @Transactional
    public BuildTask retry(Long id) {
        BuildTask task = require(id);
        if (task.getStatus() != BuildStatus.FAILED) {
            throw new BizException(ErrorCode.INVALID_PARAM, "仅失败任务可重试，当前: " + task.getStatus());
        }
        if (!task.canRetry()) {
            throw new BizException(ErrorCode.INVALID_PARAM, "已达最大重试次数");
        }
        transitionService.transition(id, BuildEvent.RETRY, "user", null);
        taskRepository.clearRetryState(id, (task.getRetryCount() == null ? 0 : task.getRetryCount()) + 1);
        return require(id);
    }

    /** 复活（ABANDONED→PENDING），重置重试并清除错误。 */
    @Transactional
    public BuildTask revive(Long id) {
        BuildTask task = require(id);
        if (task.getStatus() != BuildStatus.ABANDONED) {
            throw new BizException(ErrorCode.INVALID_PARAM, "仅已放弃任务可复活，当前: " + task.getStatus());
        }
        transitionService.transition(id, BuildEvent.REVIVE, "user", null);
        taskRepository.clearRetryState(id, 0);
        return require(id);
    }

    /** 事件分页。 */
    public PageResult<BuildEventView> events(Long id, long page, long size) {
        require(id);
        return eventRepository.page(id, page, size);
    }

    /** 状态机定义（states + transitions）。 */
    public java.util.Map<String, Object> stateMachine() {
        return java.util.Map.of(
                "states", com.maas.image.domain.entity.BuildTaskStateMachine.states(),
                "transitions", com.maas.image.domain.entity.BuildTaskStateMachine.transitions());
    }

    /** 构建产物（最近一条）。 */
    public com.maas.image.domain.vo.BuildArtifactView artifact(Long id) {
        require(id);
        return artifactRepository.findByBuildId(id).orElse(null);
    }

    /** 规约快照。 */
    public String specJson(Long id) {
        return pinLocalBaseDigest(require(id).getSpecJson());
    }

    /**
     * 将 spec 的 baseImageDigest 固定为本地 registry 当前摘要（远程源摘要本地不可解析）。
     *
     * @param specJson 规约 JSON
     * @return 已固定本地摘要的 JSON（无法解析则原样返回）
     */
    private String pinLocalBaseDigest(String specJson) {
        try {
            com.maas.image.app.support.SpecDependencies.Deps deps = specDependencies.extract(specJson);
            if (deps == null || deps.repository() == null) {
                return specJson;
            }
            // 仅本地仓基础镜像锁定本地摘要；公网镜像不做本地锁定
            if ("public".equalsIgnoreCase(deps.origin())) {
                return specJson;
            }
            // 规约已显式固定 digest 时无需再解析 tag（避免移动 tag/上游不可达导致挂起）
            if (deps.digest() != null && !deps.digest().isBlank()) {
                return specJson;
            }
            String repo = com.maas.image.app.support.ImageRefs.repositoryOf(deps.repository());
            String tag = deps.tag() == null || deps.tag().isBlank() ? "latest" : deps.tag();
            String digest = registryClient.resolveDigest(repo, tag).orElse(null);
            if (digest == null || digest.isBlank()) {
                return specJson;
            }
            return com.maas.image.app.support.SpecDependencies.withBaseDigest(specJson, digest);
        } catch (Exception ex) {  // noqa: BLE001
            log.warn("[IMAGE BUILD] pin base digest failed: {}", ex.getMessage());
            return specJson;
        }
    }

    /** 生成的 Dockerfile（快照）。 */
    public String dockerfile(Long id) {
        return require(id).getDockerfile();
    }

    /** 依赖视图（baseImage 仓库 + 锁定摘要 + 上游任务）。 */
    public BuildTaskDependency dependency(Long id) {
        BuildTask t = require(id);
        var deps = specDependencies.extract(t.getSpecJson());
        java.util.List<String> digests = new java.util.ArrayList<>();
        // 优先展示本地 registry 当前摘要（历史任务存的可能是远程源摘要）
        if (deps != null && deps.repository() != null && (deps.digest() == null || deps.digest().isBlank())) {
            String repo = com.maas.image.app.support.ImageRefs.repositoryOf(deps.repository());
            String tag = deps.tag() == null || deps.tag().isBlank() ? "latest" : deps.tag();
            registryClient.resolveDigest(repo, tag).ifPresent(digests::add);
        }
        if (digests.isEmpty() && deps != null && deps.digest() != null) {
            digests.add(deps.digest());
        }
        BuildTask producer = deps == null ? null
                : taskRepository.findLatestByOutputRepository(deps.repository()).orElse(null);
        return new BuildTaskDependency(deps == null ? null : deps.baseImage(),
                deps == null ? null : deps.repository(), digests,
                producer == null ? null : producer.getId(),
                producer == null || producer.getStatus() == null ? null : producer.getStatus().wire());
    }

    /** 规约对比：当前 vs 上一次同 spec_hash 成功任务。 */
    public BuildTaskSpecDiff specDiff(Long id) {
        BuildTask t = require(id);
        BuildTask prev = taskRepository.findPreviousSucceededBySpecHash(
                TenantContext.getTenantId(), t.getSpecHash(), t.getId()).orElse(null);
        return new BuildTaskSpecDiff(prev == null ? null : prev.getId(),
                prev == null ? null : prev.getSpecJson(), t.getSpecJson());
    }

    /** 依赖视图。 */
    public record BuildTaskDependency(String baseImage, String repository, java.util.List<String> digests,
                                      Long producerId, String producerStatus) {
    }

    /** 规约对比。 */
    public record BuildTaskSpecDiff(Long previousId, String previousSpecJson, String currentSpecJson) {
    }

    /** 事件游标查询（sequence_number > after，升序）。 */
    public java.util.List<BuildEventView> eventsAfter(Long id, long after, int limit) {
        require(id);
        return eventRepository.listAfter(id, after, limit);
    }

    /** 失败分型 + 退避计划（可重试且未耗尽时设置 next_retry_at）。 */
    private void applyRetryPlan(BuildTask task) {
        String cls = retryPolicy.classify(task.getErrorCode(), task.getErrorMessage());
        task.setErrorClass(cls);
        int rc = task.getRetryCount() == null ? 0 : task.getRetryCount();
        int max = task.getMaxRetries() == null ? 3 : task.getMaxRetries();
        if ("retryable".equals(cls) && rc < max) {
            task.setNextRetryAt(OffsetDateTime.now().plusNanos(retryPolicy.backoffMs(rc) * 1_000_000L));
        } else {
            task.setNextRetryAt(null);
        }
    }

    /** 注册产物对基础镜像的依赖（M2-c 扇出重建用）。 */
    private void recordDependency(BuildTask task, Long artifactId) {
        try {
            com.maas.image.app.support.SpecDependencies.Deps deps = specDependencies.extract(task.getSpecJson());
            if (deps == null || deps.repository() == null || deps.repository().isBlank()) {
                return;
            }
            dependencyRepository.record(0L, artifactId, task.getId(), task.getSpecId(), task.getSpecJson(),
                    stripTag(task.getImageRepository()), tagOfRef(task.getImageRepository()),
                    deps.repository(), deps.digest());
        } catch (Exception ex) {  // noqa: BLE001 - 依赖注册失败不影响构建
            log.warn("[IMAGE DEP] record failed build={}: {}", task.getId(), ex.getMessage());
        }
    }

    /**
     * 记录构建产物（幂等）：产物行 + 结构档案/组件 + 依赖注册。
     *
     * @param task 构建任务
     * @param img  result 事件中的 image 对象
     * @return 产物 ID；缺少 repository/digest 时返回 null
     */
    private Long recordBuiltArtifact(BuildTask task, JsonNode img) {
        String repository = img.path("repository").asText(null);
        String digest = img.path("digest").asText(null);
        if (repository == null || repository.isBlank() || digest == null || digest.isBlank()) {
            log.warn("[IMAGE BUILD] artifact not recorded task={} repository={} digest={}",
                    task.getId(), repository, digest);
            return null;
        }
        var existing = artifactRepository.findByBuildId(task.getId());
        if (existing.isPresent()) {
            return existing.get().id();
        }
        // 唯一键 (tenant, repository, digest, tag) 去重：同一镜像可能由不同构建产出 → 复用既有产物，避免冲突
        var sameImage = artifactRepository.findByRepoDigestTag(stripTag(repository), digest, tagOfRef(repository));
        if (sameImage.isPresent()) {
            log.info("[IMAGE BUILD] artifact reused by digest task={} artifact={} digest={}",
                    task.getId(), sameImage.get().id(), digest);
            return sameImage.get().id();
        }
        Long size = img.hasNonNull("sizeBytes") ? img.path("sizeBytes").asLong() : null;
        try {
            Long artifactId = artifactRepository.save(task.getId(), stripTag(repository), tagOfRef(repository),
                    digest, img.path("platforms").toString(), size, null,
                    img.hasNonNull("sbom") ? img.path("sbom").toString() : null,
                    img.hasNonNull("scan") ? img.path("scan").toString() : null,
                    img.path("signature").asText(null));
            ingestBuildOutput(artifactId, repository, digest, img);
            recordDependency(task, artifactId);
            return artifactId;
        } catch (org.springframework.dao.DataIntegrityViolationException ex) {
            // 并发上报：唯一键冲突。注意失败语句已使事务中止，catch 内不得再查库。
            log.info("[IMAGE BUILD] artifact conflict task={} digest={}", task.getId(), digest);
            return null;
        }
    }

    /**
     * 迟到结果对账：任务已终态（或不可再转）但 builder 已成功推送 → 补记产物/索引，不改变状态。
     *
     * <p>幂等：已有产物则跳过；审计事件 type=late_result。</p>
     *
     * @param task   构建任务（终态或 FAILED）
     * @param event  result 事件 JSON
     * @param reason 迟到原因（terminal-xxx / late-xxx / reconciler）
     * @return 是否新补记了产物
     */
    @Transactional
    public boolean reconcileLateResult(BuildTask task, JsonNode event, String reason) {
        JsonNode img = event.path("image");
        String digest = img.path("digest").asText(null);
        if (digest == null || digest.isBlank()) {
            log.info("[IMAGE BUILD] late result without digest task={} reason={}", task.getId(), reason);
            return false;
        }
        if (artifactRepository.findByBuildId(task.getId()).isPresent()) {
            return false;
        }
        Long artifactId = recordBuiltArtifact(task, img);
        if (artifactId == null) {
            return false;
        }
        // 回填镜像元数据（不改状态/完成时间，保持终态不可回溯）
        if (task.getImageRepository() == null) {
            BuildTask latest = taskRepository.findById(task.getId()).orElse(task);
            latest.setImageRepository(img.path("repository").asText(null));
            latest.setImageDigest(digest);
            latest.setImageSizeBytes(img.hasNonNull("sizeBytes") ? img.path("sizeBytes").asLong() : null);
            taskRepository.update(latest);
        }
        ObjectNode detail = objectMapper.createObjectNode();
        detail.put("reason", reason);
        detail.put("digest", digest);
        detail.put("status", task.getStatus() == null ? null : task.getStatus().wire());
        eventRepository.append(task.getId(), "late_result", detail.toString());
        metrics.buildLateResult();
        log.info("[IMAGE BUILD] late result reconciled task={} status={} reason={} artifact={} digest={}",
                task.getId(), task.getStatus() == null ? null : task.getStatus().wire(), reason, artifactId, digest);
        return true;
    }

    /** 构建产物：结构档案 + 构件/特征（优先解析已有 SBOM，否则入扫描任务）。 */
    private void ingestBuildOutput(Long artifactId, String repository, String digest, JsonNode img) {
        if (artifactId == null) {
            return;
        }
        // registry 边界统一归一化：去 host 前缀与 tag
        String repoPath = com.maas.image.app.support.ImageRefs.repositoryOf(repository);
        try {
            inspectionService.inspect("artifact", artifactId, TenantContext.getTenantId(), repoPath, digest,
                    null, null);
        } catch (Exception ex) {  // noqa: BLE001
            log.warn("[IMAGE BUILD] artifact inspection failed id={}: {}", artifactId, ex.getMessage());
        }
        try {
            if (img.hasNonNull("sbom")) {
                sbomIngestService.ingest("artifact", artifactId, img.path("sbom").toString());
            } else {
                contentScanService.create("artifact", artifactId, repoPath, digest);
            }
        } catch (Exception ex) {  // noqa: BLE001
            log.warn("[IMAGE BUILD] artifact component ingest failed id={}: {}", artifactId, ex.getMessage());
        }
    }

    /**
     * 摄入构建事件（builder 上报）：progress/log/result/error。
     *
     * <p>迟到结果对账：任务已终态（或不可再转，如 timeout→failed）后收到 succeeded result 时，
     * 不改变状态（终态不可回溯），仅补记产物/索引并留审计事件（ADR-0012/0013）。</p>
     *
     * @param id        构建 ID
     * @param eventJson 事件 JSON（build-event.schema.json）
     */
    @Transactional
    public void ingestEvent(Long id, String eventJson) {
        BuildTask task = require(id);
        JsonNode event;
        try {
            event = objectMapper.readTree(eventJson);
        } catch (Exception ex) {  // noqa: BLE001
            throw new BizException(ErrorCode.INVALID_PARAM, "事件 JSON 解析失败: " + ex.getMessage());
        }
        String type = event.path("type").asText("");
        if (!"dockerfile".equals(type)) {
            eventRepository.append(id, type, eventJson);
        }
        boolean succeededResult = "result".equals(type)
                && "succeeded".equals(event.path("status").asText());
        if (task.isTerminal()) {
            if (succeededResult) {
                reconcileLateResult(task, event, "terminal-" + task.getStatus().wire());
            } else {
                log.info("[IMAGE BUILD] ignore event for terminal task {} type={}", id, type);
            }
            return;
        }
        switch (type) {
            case "progress" -> {
                if (task.getStatus() == BuildStatus.PENDING) {
                    task = transitionService.transition(id, BuildEvent.RESOURCE_ACQUIRED, "system", null);
                }
                int incoming = event.path("percent").asInt(task.getProgress() == null ? 0 : task.getProgress());
                int current = task.getProgress() == null ? 0 : task.getProgress();
                task.setProgress(Math.max(current, incoming));   // 单调：只增不减
                String rawPhase = event.path("phase").asText(null);
                // B0：phase 归一化（未知归入 building）
                String phase = BuildPhase.normalize(rawPhase);
                if (rawPhase != null && !BuildPhase.isKnown(rawPhase)) {
                    log.info("[IMAGE BUILD] unknown phase={} task={} -> normalized={}", rawPhase, id, phase);
                }
                boolean phaseChanged = !phase.equals(task.getPhase());
                task.setPhase(phase);
                taskRepository.update(task);
                // 刷新心跳：phase 变更重置 phase_started_at；按 phase TTL 设置截止
                OffsetDateTime now = OffsetDateTime.now();
                taskRepository.updateHeartbeat(task.getId(), phase, phaseChanged ? now : null,
                        now.plus(buildTtl.forPhase(phase == null ? task.getPhase() : phase)));
            }
            case "log" -> log.debug("[IMAGE BUILD] task={} log={}", id, event.path("message").asText(""));
            case "dockerfile" -> {
                task.setDockerfile(event.path("content").asText(null));
                taskRepository.update(task);
                log.info("[IMAGE BUILD] dockerfile stored id={} bytes={}", id,
                        task.getDockerfile() == null ? 0 : task.getDockerfile().length());
            }
            case "result" -> {
                if ("succeeded".equals(event.path("status").asText())) {
                    JsonNode img = event.path("image");
                    if (task.getStatus() == BuildStatus.PENDING) {
                        task = transitionService.transition(id, BuildEvent.RESOURCE_ACQUIRED, "system", null);
                    }
                    if (!com.maas.image.domain.entity.BuildTaskStateMachine.can(task.getStatus(), BuildEvent.PUSH_OK)) {
                        // 非终态但不可再转（如 timeout→FAILED 后迟到）：不改状态，仅对账产物
                        reconcileLateResult(task, event, "late-" + task.getStatus().wire());
                        return;
                    }
                    task = transitionService.transition(id, BuildEvent.PUSH_OK, "system", null);
                    task.setProgress(100);   // 成功即 100%（终态归一化）
                    task.setImageRepository(img.path("repository").asText(null));
                    task.setImageDigest(img.path("digest").asText(null));
                    task.setImageSizeBytes(img.hasNonNull("sizeBytes") ? img.path("sizeBytes").asLong() : null);
                    metrics.buildResult("succeeded");
                    taskRepository.update(task);
                    recordBuiltArtifact(task, img);
                } else if ("cancelled".equals(event.path("status").asText())) {
                    transitionService.transition(id, BuildEvent.CANCEL, "system", null);
                    metrics.buildResult("cancelled");
                } else {
                    task = transitionService.transition(id, BuildEvent.BUILD_FAIL, "system", null);
                    task.setErrorCode("BUILD_FAILED");
                    task.setErrorMessage("builder returned status=" + event.path("status").asText());
                    applyRetryPlan(task);
                    metrics.buildResult("failed");
                    taskRepository.update(task);
                }
            }
            case "error" -> {
                task = transitionService.transition(id, BuildEvent.BUILD_FAIL, "system", null);
                task.setErrorCode(event.path("code").asText("BUILD_FAILED"));
                task.setErrorMessage(event.path("message").asText("build error"));
                applyRetryPlan(task);
                metrics.buildResult("failed");
                taskRepository.update(task);
            }
            default -> log.warn("[IMAGE BUILD] unknown event type={} task={}", type, id);
        }
    }

    private BuildTask require(Long id) {
        return taskRepository.findById(id)
                .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "构建任务不存在: " + id));
    }
}
