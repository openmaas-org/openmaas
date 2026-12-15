/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.node.app.service;

import com.baomidou.mybatisplus.core.toolkit.IdWorker;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.maas.common.core.error.ErrorCode;
import com.maas.common.core.exception.BizException;
import com.maas.common.runtime.ws.WsPayloads;
import com.maas.common.web.security.UserContext;
import com.maas.node.adapter.ws.NodeSessionRegistry;
import com.maas.node.domain.entity.Node;
import com.maas.node.app.support.NodeArch;
import com.maas.node.domain.entity.NodeComponent;
import com.maas.node.domain.entity.NodeEvent;
import com.maas.node.domain.repository.NodeComponentRepository;
import com.maas.node.domain.repository.NodeEventRepository;
import com.maas.node.app.port.RegistryClient;
import com.maas.node.app.support.NodeListCache;
import com.maas.node.domain.repository.NodeRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 节点注册中心：注册/心跳/对账/禁用/移除/GC 的全生命周期管理。
 *
 * <p>分层：app。</p>
 */
@Service
public class NodeRegistryService {

    private static final Logger log = LoggerFactory.getLogger(NodeRegistryService.class);

    private final NodeRepository repository;
    private final NodeComponentRepository componentRepository;
    private final NodeEventRepository eventRepository;
    private final NodeCommandService commandService;
    private final NodeSessionRegistry sessionRegistry;
    private final RegistryClient registryClient;
    private final ObjectMapper objectMapper;
    private final String agentImage;
    private final boolean autoUpdateAgent;
    private final long updateCooldownMillis;
    /** registry 信息缓存：image → [ManifestInfo, expireAt]。 */
    private final Map<String, Object[]> manifestCache = new ConcurrentHashMap<>();
    /** 最近一次自动更新尝试：nodeId → epoch ms。 */
    private final Map<String, Long> lastUpdateAttempt = new ConcurrentHashMap<>();
    private final NodeListCache listCache;
    private final ComponentCatalogService catalogService;
    private final NodeMetricsService nodeMetricsService;
    /** 单个组件对账使用独立事务，坏组件不得回滚心跳。 */
    private final TransactionTemplate componentTx;

    public NodeRegistryService(NodeRepository repository,
                               NodeComponentRepository componentRepository,
                               NodeEventRepository eventRepository,
                               NodeCommandService commandService,
                               NodeSessionRegistry sessionRegistry,
                               RegistryClient registryClient,
                               ObjectMapper objectMapper,
                               @Value("${maas.node.agent-image:}") String agentImage,
                               @Value("${maas.node.auto-update-agent:false}") boolean autoUpdateAgent,
                               @Value("${maas.node.update-cooldown-seconds:300}") long updateCooldownSeconds,
                               NodeListCache listCache,
                               ComponentCatalogService catalogService,
                               NodeMetricsService nodeMetricsService,
                               PlatformTransactionManager transactionManager) {
        this.repository = repository;
        this.componentRepository = componentRepository;
        this.eventRepository = eventRepository;
        this.commandService = commandService;
        this.sessionRegistry = sessionRegistry;
        this.registryClient = registryClient;
        this.objectMapper = objectMapper;
        this.agentImage = agentImage;
        this.autoUpdateAgent = autoUpdateAgent;
        this.updateCooldownMillis = updateCooldownSeconds * 1000L;
        this.listCache = listCache;
        this.catalogService = catalogService;
        this.nodeMetricsService = nodeMetricsService;
        this.componentTx = new TransactionTemplate(transactionManager);
        this.componentTx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    /**
     * 处理 NODE_AGENT_REGISTER：被禁用/移除的节点拒绝注册。
     *
     * @param nodeId   节点业务标识
     * @param tenantId 租户 ID
     * @param payload  注册负载
     * @return 节点实体
     * @throws BizException 节点已被阻止接入 40300
     */
    @Transactional
    public Node register(String nodeId, long tenantId, WsPayloads.NodeAgentRegister payload) {
        listCache.bump();
        Node existing = repository.findByNodeId(nodeId).orElse(null);
        if (existing != null && existing.isBlocked()) {
            throw new BizException(ErrorCode.FORBIDDEN, "节点已被禁用或移除，拒绝注册");
        }
        WsPayloads.NodeEnv env = payload.env();
        int gpuCount = env == null || env.gpus() == null ? 0 : env.gpus().size();
        String vendor = firstVendor(env);
        int components = payload.components() == null ? 0 : payload.components().size();
        OffsetDateTime now = OffsetDateTime.now();

        Node node = existing != null ? existing : new Node();
        boolean isNew = node.getId() == null;
        if (isNew) {
            node.setNodeId(nodeId);
            node.setTenantId(tenantId);
            node.setRegisteredAt(now);
            node.setStatus(Node.STATUS_OFFLINE);
        }
        String oldVersion = existing == null ? null : existing.getAgentVersion();
        String oldDigest = existing == null ? null : existing.getAgentDigest();
        node.applyEnv(payload.hostname(), payload.ipAddress(), payload.agentVersion(), vendor,
                toJson(env), gpuCount);
        if (payload.image() != null && !payload.image().isBlank()) {
            node.setAgentImage(payload.image());
        } else if (payload.agentVersion() != null && !payload.agentVersion().isBlank()
                && agentImage != null && !agentImage.isBlank()) {
            // 旧版 agent 未上报镜像引用：由配置仓库 + 版本推导，避免展示陈旧路径
            node.setAgentImage(repoOf(agentImage) + ":" + payload.agentVersion());
        }
        if (payload.imageDigest() != null && !payload.imageDigest().isBlank()) {
            node.setAgentDigest(payload.imageDigest());
        }
        // 始终以本次上报为准：旧 agent 无 capability 时清空，避免残留过期能力（F5）
        node.setCapabilityJson(payload.capability() == null ? null : payload.capability().toString());
        node.touch(components, now);
        boolean agentChanged = existing != null
                && (differs(oldVersion, payload.agentVersion())
                        || differs(oldDigest, node.getAgentDigest()));
        if (agentChanged) {
            node.setAgentUpdatedAt(now);
            record(nodeId, tenantId, "agent_update",
                    oldVersion + " -> " + payload.agentVersion());
        }
        if (isNew) {
            repository.save(node);
            record(nodeId, tenantId, "register", payload.hostname());
        } else {
            repository.update(node);
        }
        reconcile(nodeId, payload.components());
        log.info("[NODE REGISTER] nodeId={} host={} vendor={} gpus={} components={}",
                nodeId, payload.hostname(), vendor, gpuCount, components);
        return node;
    }

    /**
     * 处理 NODE_AGENT_HEARTBEAT：被阻止接入的节点忽略。
     *
     * @param nodeId  节点业务标识
     * @param payload 心跳负载
     */
    @Transactional
    public void heartbeat(String nodeId, WsPayloads.NodeAgentHeartbeat payload) {
        listCache.bump();
        Node node = repository.findByNodeId(nodeId).orElse(null);
        if (node == null || node.isBlocked()) {
            return;
        }
        int components = payload.components() == null ? 0 : payload.components().size();
        OffsetDateTime now = OffsetDateTime.now();
        nodeMetricsService.record(nodeId, payload.metrics());
        node.setEnvJson(withRuntimeStats(node.getEnvJson(), payload.memFreeBytes(),
                payload.diskFreeBytes(), now));
        repository.update(node);
        repository.touchHeartbeat(nodeId, now, components);
        reconcile(nodeId, payload.components());
        if (autoUpdateAgent && updateAvailable(node)) {
            long last = lastUpdateAttempt.getOrDefault(nodeId, 0L);
            if (System.currentTimeMillis() - last > updateCooldownMillis) {
                lastUpdateAttempt.put(nodeId, System.currentTimeMillis());
                updateAgent(nodeId);
            }
        }
    }

    /** 把心跳中的内存/磁盘快照合并进 envJson，供候选节点准入使用。 */
    private String withRuntimeStats(String envJson, Long memFreeBytes, Long diskFreeBytes,
                                    OffsetDateTime at) {
        try {
            com.fasterxml.jackson.databind.node.ObjectNode root = envJson == null || envJson.isBlank()
                    ? objectMapper.createObjectNode()
                    : (com.fasterxml.jackson.databind.node.ObjectNode) objectMapper.readTree(envJson);
            if (memFreeBytes != null) {
                root.put("memFreeBytes", memFreeBytes);
            }
            if (diskFreeBytes != null) {
                root.put("diskFreeBytes", diskFreeBytes);
            }
            root.put("runtimeStatsAt", at.toString());
            return objectMapper.writeValueAsString(root);
        } catch (Exception ex) {  // noqa: BLE001 - 快照失败不影响心跳
            log.debug("[NODE HEARTBEAT] merge runtime stats failed: {}", ex.getMessage());
            return envJson;
        }
    }

    /** 组件对账：上报为准；节点侧缺失的运行中组件置 stopped。 */
    private void reconcile(String nodeId, List<WsPayloads.ComponentStatus> reported) {
        List<NodeComponent> stored = componentRepository.listByNodeId(nodeId);
        Set<String> reportedIds = new HashSet<>();
        long tenantId = repository.findByNodeId(nodeId).map(n -> n.getTenantId() == null ? 0L : n.getTenantId())
                .orElse(0L);
        if (reported != null) {
            for (WsPayloads.ComponentStatus status : reported) {
                if (status.componentId() == null || status.componentId().isBlank()) {
                    continue;
                }
                reportedIds.add(status.componentId());
                try {
                    componentTx.executeWithoutResult(ignored -> reconcileOne(nodeId, tenantId, status));
                } catch (Exception ex) {  // noqa: BLE001 - 单个组件异常不得阻断心跳
                    log.warn("[NODE RECONCILE] component={} node={} failed: {}",
                            status.componentId(), nodeId, ex.getMessage());
                }
            }
        }
        for (NodeComponent c : stored) {
            boolean active = NodeComponent.STATUS_REMOVED.equals(c.getStatus())
                    || NodeComponent.STATUS_UNKNOWN.equals(c.getStatus());
            if (!reportedIds.contains(c.getComponentId()) && !active) {
                c.setStatus("stopped");
                componentRepository.update(c);
            }
        }
    }

    /** 单个组件对账（独立事务，异常只回滚该组件）。 */
    private void reconcileOne(String nodeId, long tenantId, WsPayloads.ComponentStatus status) {
        var existing = componentRepository.findByComponentId(status.componentId());
        if (existing.isPresent()) {
            NodeComponent c = existing.get();
            c.setStatus(status.status());
            c.setContainerId(status.containerId());
            componentRepository.update(c);
            return;
        }
        // 纳管节点上未注册的平台容器（如 compose 预置：componentId=platform:<role>）
        String cid = status.componentId();
        boolean preset = cid.startsWith("platform:");
        String role = preset ? cid.substring("platform:".length()) : status.role();
        NodeComponent c = new NodeComponent();
        c.setTenantId(tenantId);
        c.setComponentId(cid);
        c.setNodeId(nodeId);
        c.setRole(role);
        c.setName(clip(preset ? role : (status.name() == null || status.name().isBlank() ? cid : status.name()), 64));
        c.setStatus(status.status());
        c.setContainerId(status.containerId());
        var cat = catalogService.catalog(null).stream()
                .filter(x -> x.role().equals(role)).findFirst().orElse(null);
        c.setImage(cat != null ? cat.repository() : status.image());
        String rawTag = cat != null ? cat.defaultTag() : status.tag();
        c.setTag(clip(tagOnly(rawTag), 64));
        c.setImageDigest(clip(digestOnly(rawTag), 80));
        c.setReplicas(1);
        componentRepository.save(c);
    }

    /** 列出节点（内存缓存短 TTL）。 */
    public List<Node> listAll() {
        List<Node> cached = listCache.get();
        if (cached != null) {
            return cached;
        }
        List<Node> all = repository.listAll();
        listCache.put(all);
        return all;
    }

    /** 分页查询节点（DB 级过滤/分页，不走缓存）。 */
    public com.maas.common.core.result.PageResult<Node> page(String status, String keyword,
                                                             boolean includeDecommissioned,
                                                             long page, long size) {
        return repository.page(status, keyword, includeDecommissioned, page, size);
    }

    /** 重命名节点（人类可读名称）。 */
    @Transactional
    public Node rename(String nodeId, String name) {
        listCache.bump();
        if (name == null || name.isBlank()) {
            throw new BizException(ErrorCode.INVALID_PARAM, "名称不能为空");
        }
        Node node = require(nodeId);
        node.setHostname(name.trim());
        repository.update(node);
        record(nodeId, node.getTenantId(), "rename", name.trim());
        return node;
    }

    /** 是否存在可用更新（版本号或镜像摘要不一致）。 */
    public boolean updateAvailable(Node node) {
        return buildUpdateInfo(node).updateAvailable();
    }

    /** 单个镜像制品引用（当前/目标）。 */
    public record ArtifactRef(String image, String version, String digest) {
    }

    /**
     * 节点代理更新对比信息。
     *
     * @param updateAvailable 是否可更新
     * @param reason          更新原因：version/digest/registry_unreachable/none
     * @param current         当前节点上的镜像引用
     * @param target          控制面期望的镜像引用
     */
    public record AgentUpdateInfo(boolean updateAvailable, String reason,
                                  ArtifactRef current, ArtifactRef target,
                                  String nodeArch, List<String> targetPlatforms) {
        /** 兼容旧调用：不含架构信息的更新信息。 */
        public AgentUpdateInfo(boolean updateAvailable, String reason,
                               ArtifactRef current, ArtifactRef target) {
            this(updateAvailable, reason, current, target, null, List.of());
        }
    }

    /**
     * 构建更新对比信息（当前 vs 目标：镜像路径/版本/摘要）。
     *
     * <p>判定：版本不一致优先；非语义化 tag（如 latest）无法比对版本 → 用摘要兜底；
     * 摘要按节点架构匹配平台子清单，取不到回退 index 摘要。</p>
     *
     * @param node 节点
     * @return 更新信息；未配置期望镜像时返回 none
     */
    public AgentUpdateInfo buildUpdateInfo(Node node) {
        if (node == null || agentImage == null || agentImage.isBlank()) {
            return new AgentUpdateInfo(false, "none", null, null);
        }
        String desiredVersion = tagOf(agentImage);
        String currentImage = currentImage(node);
        ArtifactRef current = new ArtifactRef(currentImage, node.getAgentVersion(), node.getAgentDigest());
        boolean versionMismatch = desiredVersion != null && node.getAgentVersion() != null
                && !desiredVersion.equals(node.getAgentVersion());
        boolean mutableTag = desiredVersion == null || !desiredVersion.matches("\\d+\\.\\d+\\.\\d+.*");
        // 更新检测：短缓存(15s)实时性 + 索引/平台子清单精确比对
        RegistryClient.ManifestInfo info = manifestInfoCached(agentImage);
        return buildUpdateInfo(node, info);
    }

    /** 仅当 manifest 缓存新鲜时构建更新信息（不触发网络查询，供列表使用）。 */
    public AgentUpdateInfo buildUpdateInfoCached(Node node) {
        if (node == null || agentImage == null || agentImage.isBlank()) {
            return new AgentUpdateInfo(false, "none", null, null);
        }
        Object[] entry = manifestCache.get(agentImage);
        if (entry == null || System.currentTimeMillis() > (Long) entry[1]) {
            return null;
        }
        return buildUpdateInfo(node, (RegistryClient.ManifestInfo) entry[0]);
    }

    /** 基于 manifest 信息构建更新对比信息。 */
    private AgentUpdateInfo buildUpdateInfo(Node node, RegistryClient.ManifestInfo info) {
        String desiredVersion = tagOf(agentImage);
        String currentImage = currentImage(node);
        String arch = normalizeArch(nodeArch(node));
        ArtifactRef current = new ArtifactRef(currentImage, node.getAgentVersion(), node.getAgentDigest());
        boolean versionMismatch = desiredVersion != null && node.getAgentVersion() != null
                && !desiredVersion.equals(node.getAgentVersion());
        boolean mutableTag = desiredVersion == null || !desiredVersion.matches("\\d+\\.\\d+\\.\\d+.*");
        List<String> platforms = List.copyOf(info.platformDigests().keySet());
        boolean archSupported = arch == null || info.platformDigests().isEmpty()
                || NodeArch.supported(info.platformDigests().keySet(), arch);
        if (info.reachable() && !archSupported) {
            return new AgentUpdateInfo(false, "no_arch_image", current,
                    new ArtifactRef(agentImage, desiredVersion, null), arch, platforms);
        }
        String targetDigest = resolveDigest(info, arch);
        ArtifactRef target = new ArtifactRef(agentImage, desiredVersion, targetDigest);
        boolean nodeDigestKnown = node.getAgentDigest() != null && !node.getAgentDigest().isBlank();
        boolean matchesIndex = nodeDigestKnown && node.getAgentDigest().equals(info.digest());
        boolean matchesPlatform = nodeDigestKnown && info.platformDigests().containsValue(node.getAgentDigest());
        boolean digestMismatch = mutableTag && nodeDigestKnown && info.reachable()
                && !matchesIndex && !matchesPlatform;
        boolean update = versionMismatch || digestMismatch;
        String reason;
        if (versionMismatch) {
            reason = "version";
        } else if (digestMismatch) {
            reason = "digest";
        } else if (!info.reachable() && mutableTag) {
            reason = "registry_unreachable";
        } else {
            reason = "none";
        }
        return new AgentUpdateInfo(update, reason, current, target, arch, platforms);
    }

    /** 刷新更新检测（清除 manifest 缓存并重新比对），用于手动“完全实时”检测。 */
    public AgentUpdateInfo refreshUpdateInfo(String nodeId) {
        Node node = require(nodeId);
        if (agentImage != null && !agentImage.isBlank()) {
            manifestCache.remove(agentImage);
        }
        return buildUpdateInfo(node);
    }

    /** 目标摘要：按节点架构匹配平台子清单，取不到回退 index 摘要。 */
    private String resolveDigest(RegistryClient.ManifestInfo info, String arch) {
        if (!info.reachable()) {
            return null;
        }
        if (arch != null && !arch.isBlank()) {
            String key = "linux/" + normalizeArch(arch);
            String exact = info.platformDigests().get(key);
            if (exact != null) {
                return exact;
            }
            for (Map.Entry<String, String> e : info.platformDigests().entrySet()) {
                if (e.getKey().startsWith(key + "/")) {
                    return e.getValue();
                }
            }
        }
        return info.digest();
    }

    /** 当前镜像引用：优先节点上报，缺失时由配置仓库 + 版本拼装。 */
    private String currentImage(Node node) {
        if (node.getAgentImage() != null && !node.getAgentImage().isBlank()) {
            return node.getAgentImage();
        }
        if (node.getAgentVersion() == null || node.getAgentVersion().isBlank()) {
            return null;
        }
        return repoOf(agentImage) + ":" + node.getAgentVersion();
    }

    /** 去除镜像引用的 tag，返回仓库路径。 */
    private static String repoOf(String image) {
        if (image == null) {
            return null;
        }
        int slash = image.lastIndexOf('/');
        int colon = image.lastIndexOf(':');
        return colon > slash ? image.substring(0, colon) : image;
    }

    /** tag 字段只保留版本部分，digest 交给 image_digest 字段。 */
    private static String tagOnly(String raw) {
        if (raw == null) {
            return null;
        }
        int at = raw.indexOf('@');
        return at >= 0 ? raw.substring(0, at) : raw;
    }

    /** 从 tag@digest 形式提取 digest。 */
    private static String digestOnly(String raw) {
        if (raw == null) {
            return null;
        }
        int at = raw.indexOf('@');
        return at >= 0 ? raw.substring(at + 1) : null;
    }

    /** 按数据库列宽截断，避免单个组件元数据撑爆心跳事务。 */
    private static String clip(String value, int max) {
        if (value == null || value.length() <= max) {
            return value;
        }
        return value.substring(0, max);
    }

    /** 归一化 CPU 架构（委托 NodeArch）。 */
    private static String normalizeArch(String arch) {
        return NodeArch.normalize(arch);
    }

    /** 取镜像 tag（无则 null）。 */
    private static String tagOf(String image) {
        if (image == null || image.isBlank()) {
            return null;
        }
        // 镜像可能带 @sha256:...；tag 必须以 digest 之前的引用为准。
        String ref = image.split("@", 2)[0];
        int slash = ref.lastIndexOf('/');
        int colon = ref.lastIndexOf(':');
        return colon > slash ? ref.substring(colon + 1) : null;
    }

    /** 节点 CPU 架构（来自环境快照 env.arch）。 */
    private String nodeArch(Node node) {
        String json = node.getEnvJson();
        if (json == null || json.isBlank()) {
            return null;
        }
        try {
            return objectMapper.readTree(json).path("arch").asText(null);
        } catch (Exception ex) {  // noqa: BLE001 - 解析失败降级
            return null;
        }
    }

    /** 校验期望 node-agent 镜像是否包含节点架构（缺失则拒绝更新）。 */
    private void ensureAgentSupportsNodeArch(Node node) {
        if (agentImage == null || agentImage.isBlank()) {
            throw new BizException(ErrorCode.INVALID_PARAM, "未配置期望 node-agent 镜像（MAAS_AGENT_IMAGE）");
        }
        RegistryClient.ManifestInfo info = manifestInfoCached(agentImage);
        if (!info.reachable() || info.platformDigests().isEmpty()) {
            return; // 无法判定（registry 不可达/单架构 manifest）时交由节点上报结果
        }
        String arch = normalizeArch(nodeArch(node));
        if (arch == null) {
            return;
        }
        if (!NodeArch.supported(info.platformDigests().keySet(), arch)) {
            throw new BizException(ErrorCode.INVALID_PARAM,
                    "node-agent 镜像缺少节点架构 linux/" + arch + "：请构建多架构镜像后重试"
                            + "（build-components.sh --role node-agent --platform linux/amd64,linux/arm64）");
        }
    }

    /** 触发节点代理更新（下发 update_agent）。 */
    @Transactional
    public void updateAgent(String nodeId) {
        Node node = require(nodeId);
        ensureAgentSupportsNodeArch(node);
        WsPayloads.NodeCmd payload = new WsPayloads.NodeCmd(IdWorker.getIdStr(), "update_agent",
                null, null, agentImage, null, null, null, null, 300);
        commandService.recordAndSend(node.getTenantId(), nodeId, payload, actor());
        record(nodeId, node.getTenantId(), "agent_update_requested", agentImage);
    }

    /** registry manifest 信息（60s 缓存）。 */
    private RegistryClient.ManifestInfo manifestInfoCached(String image) {
        Object[] entry = manifestCache.get(image);
        long now = System.currentTimeMillis();
        if (entry != null && ((Long) entry[1]) > now) {
            return (RegistryClient.ManifestInfo) entry[0];
        }
        RegistryClient.ManifestInfo info = registryClient.query(image);
        manifestCache.put(image, new Object[]{info, now + 15_000L});
        return info;
    }

    private static boolean differs(String a, String b) {
        return a != null && b != null && !a.equals(b);
    }

    /** 节点是否被阻止接入（用于 AUTH 门禁）。 */
    public boolean isBlocked(String nodeId) {
        return repository.findByNodeId(nodeId).map(Node::isBlocked).orElse(false);
    }

    /** 按业务标识查询，不存在抛 40400。 */
    public Node require(String nodeId) {
        return repository.findByNodeId(nodeId)
                .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "节点不存在"));
    }

    /** 启用/禁用。 */
    @Transactional
    public Node setStatus(String nodeId, String status) {
        listCache.bump();
        Node node = require(nodeId);
        if (Node.STATUS_DECOMMISSIONED.equals(node.getStatus())
                || Node.STATUS_DECOMMISSIONING.equals(node.getStatus())) {
            throw new BizException(ErrorCode.INVALID_PARAM, "节点已移除，无法变更状态");
        }
        if (Node.STATUS_DISABLED.equals(status)) {
            node.disable();
            sessionRegistry.close(nodeId);
            record(nodeId, node.getTenantId(), "disable", null);
        } else if (Node.STATUS_ONLINE.equals(status) || Node.STATUS_OFFLINE.equals(status)) {
            node.enable();
            record(nodeId, node.getTenantId(), "enable", null);
        } else {
            throw new BizException(ErrorCode.INVALID_PARAM, "非法状态: " + status);
        }
        repository.update(node);
        return node;
    }

    /**
     * 移除节点：排空组件（在线则下发卸载）→ 组件 removed → 墓碑。
     *
     * @param nodeId 节点标识
     * @return 节点
     */
    @Transactional
    public Node decommission(String nodeId) {
        listCache.bump();
        Node node = require(nodeId);
        if (Node.STATUS_DECOMMISSIONED.equals(node.getStatus())) {
            return node;
        }
        node.beginDecommission();
        repository.update(node);
        boolean online = sessionRegistry.isOnline(nodeId);
        for (NodeComponent c : componentRepository.listByNodeId(nodeId)) {
            if (online && !NodeComponent.STATUS_REMOVED.equals(c.getStatus())) {
                try {
                    WsPayloads.NodeCmd payload = new WsPayloads.NodeCmd(IdWorker.getIdStr(),
                            "uninstall", c.getComponentId(), null, null, null, null, null, null, 60);
                    commandService.recordAndSend(node.getTenantId(), nodeId, payload, actor());
                } catch (Exception ex) {  // noqa: BLE001 - 排空尽力而为
                    log.warn("[NODE DECOMMISSION] uninstall failed componentId={}: {}",
                            c.getComponentId(), ex.getMessage());
                }
            }
            c.setStatus(NodeComponent.STATUS_REMOVED);
            componentRepository.update(c);
        }
        sessionRegistry.close(nodeId);
        // 乐观锁版本刷新后提交墓碑状态
        Node fresh = repository.findByNodeId(nodeId).orElse(node);
        fresh.completeDecommission();
        repository.update(fresh);
        record(nodeId, fresh.getTenantId(), "decommission", "components=" + componentRepository.listByNodeId(nodeId).size());
        return fresh;
    }

    /** 彻底删除（仅 decommissioned）。 */
    @Transactional
    public void purge(String nodeId) {
        listCache.bump();
        Node node = require(nodeId);
        if (!Node.STATUS_DECOMMISSIONED.equals(node.getStatus())) {
            throw new BizException(ErrorCode.INVALID_PARAM, "请先移除节点后再彻底删除");
        }
        componentRepository.hardDeleteByNode(nodeId);
        repository.hardDelete(nodeId);
        record(nodeId, node.getTenantId(), "purge", null);
    }

    /** 软删除节点。 */
    @Transactional
    public void softDelete(String nodeId) {
        listCache.bump();
        require(nodeId);
        sessionRegistry.close(nodeId);
        repository.softDelete(nodeId);
    }

    /** 事件列表。 */
    public List<NodeEvent> events(String nodeId) {
        return eventRepository.listByNode(nodeId);
    }

    /**
     * 列出超过阈值未心跳的在线节点 ID（只读，P4 通知用）。
     *
     * @param offlineSeconds 阈值（秒）
     * @return 超时节点 ID 列表
     */
    public java.util.List<String> listHeartbeatTimedOut(int offlineSeconds) {
        OffsetDateTime threshold = OffsetDateTime.now().minusSeconds(Math.max(1, offlineSeconds));
        java.util.List<String> ids = new java.util.ArrayList<>();
        for (Node node : repository.listByStatus(Node.STATUS_ONLINE)) {
            if (node.getLastHeartbeatAt() != null && node.getLastHeartbeatAt().isBefore(threshold)) {
                ids.add(node.getNodeId());
            }
        }
        return ids;
    }

    /**
     * 将超过阈值未心跳的在线节点置为离线，并对其组件置 unknown。
     *
     * @param offlineSeconds 阈值（秒）
     * @return 置离线的节点数
     */
    @Transactional
    public int markOffline(int offlineSeconds) {
        OffsetDateTime threshold = OffsetDateTime.now().minusSeconds(Math.max(1, offlineSeconds));
        int marked = 0;
        for (Node node : repository.listByStatus(Node.STATUS_ONLINE)) {
            if (node.getLastHeartbeatAt() != null && node.getLastHeartbeatAt().isBefore(threshold)) {
                node.setStatus(Node.STATUS_OFFLINE);
                repository.update(node);
                for (NodeComponent c : componentRepository.listByNodeId(node.getNodeId())) {
                    if (c.getStatus() != null && !NodeComponent.STATUS_REMOVED.equals(c.getStatus())) {
                        c.setStatus(NodeComponent.STATUS_UNKNOWN);
                        componentRepository.update(c);
                    }
                }
                record(node.getNodeId(), node.getTenantId(), "offline", null);
                marked++;
            }
        }
        int affected = marked + repository.markOfflineBefore(threshold);
        if (affected > 0) {
            log.info("[NODE OFFLINE] marked {} node(s) offline", affected);
        }
        return affected;
    }

    /**
     * 离线 GC：离线超 N 天且无运行组件 → 自动移除（可配）/仅记录；清理孤儿组件。
     *
     * @param days   离线天数阈值
     * @param auto   true=自动 decommission，false=仅记录
     * @return 处理/提示的节点数
     */
    @Transactional
    public int gcOffline(int days, boolean auto) {
        OffsetDateTime threshold = OffsetDateTime.now().minusDays(Math.max(1, days));
        int count = 0;
        for (Node node : repository.listByStatus(Node.STATUS_OFFLINE)) {
            if (node.getLastHeartbeatAt() == null || node.getLastHeartbeatAt().isAfter(threshold)) {
                continue;
            }
            boolean hasRunning = componentRepository.listByNodeId(node.getNodeId()).stream()
                    .anyMatch(c -> "running".equals(c.getStatus()) || "deploying".equals(c.getStatus()));
            if (hasRunning) {
                continue;
            }
            count++;
            if (auto) {
                decommission(node.getNodeId());
                log.info("[NODE GC] auto decommissioned nodeId={}", node.getNodeId());
            }
        }
        // 孤儿组件（节点不存在）→ removed
        for (NodeComponent c : componentRepository.listAll()) {
            if (!NodeComponent.STATUS_REMOVED.equals(c.getStatus())
                    && repository.findByNodeId(c.getNodeId()).isEmpty()) {
                c.setStatus(NodeComponent.STATUS_REMOVED);
                componentRepository.update(c);
            }
        }
        return count;
    }

    private void record(String nodeId, long tenantId, String type, String detail) {
        NodeEvent event = new NodeEvent();
        event.setNodeId(nodeId);
        event.setTenantId(tenantId);
        event.setType(type);
        event.setDetail(detail);
        event.setActor(actor());
        eventRepository.save(event);
    }

    private String actor() {
        return UserContext.get() == null ? "system" : UserContext.get().getUsername();
    }

    private String firstVendor(WsPayloads.NodeEnv env) {
        if (env == null || env.gpus() == null || env.gpus().isEmpty()) {
            return null;
        }
        return env.gpus().get(0).vendor();
    }

    private String toJson(Object value) {
        if (value == null) {
            return null;
        }
        try {
            return objectMapper.writeValueAsString(value);
        } catch (Exception ex) {
            log.warn("[NODE REGISTER] env json serialize failed: {}", ex.getMessage());
            return null;
        }
    }
}
