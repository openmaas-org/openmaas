/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.serving.app.service;

import com.maas.serving.app.support.InferConfig;

import com.maas.common.core.tenant.TenantContext;
import com.maas.serving.domain.entity.InferenceInstance;
import com.maas.serving.domain.port.ArtifactCatalogClient;
import com.maas.serving.domain.port.BaseModelCatalogClient;
import com.maas.serving.domain.port.InferenceCommandPort;
import com.maas.serving.domain.repository.InferenceInstanceRepository;
import com.maas.serving.domain.vo.InstanceStatus;
import com.maas.serving.domain.vo.ServeAssignment;
import com.maas.serving.infrastructure.rpc.SchedulerPolicyClient;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 推理实例下发服务（app 层）。
 *
 * <p>分层：app。组装 serveSpec 并下发；无在线 inference worker 时保持 creating，待 NODE_REGISTER 重派。</p>
 */
@Service
public class InferenceDispatchService {

    private static final Logger log = LoggerFactory.getLogger(InferenceDispatchService.class);

    private final InferenceInstanceRepository instanceRepository;
    private final ArtifactCatalogClient artifactCatalogClient;
    private final BaseModelCatalogClient baseModelCatalogClient;
    private final InferenceCommandPort commandPort;
    private final SchedulerPolicyClient policyClient;
    private final int defaultPort;

    public InferenceDispatchService(InferenceInstanceRepository instanceRepository,
                                    ArtifactCatalogClient artifactCatalogClient,
                                    BaseModelCatalogClient baseModelCatalogClient,
                                    InferenceCommandPort commandPort,
                                    SchedulerPolicyClient policyClient,
                                    @Value("${maas.serving.default-port:8000}") int defaultPort) {
        this.instanceRepository = instanceRepository;
        this.artifactCatalogClient = artifactCatalogClient;
        this.baseModelCatalogClient = baseModelCatalogClient;
        this.commandPort = commandPort;
        this.policyClient = policyClient;
        this.defaultPort = defaultPort;
    }

    /**
     * 有在线 server 时下发部署。
     *
     * @param instance 实例
     */
    @Transactional
    public void dispatchIfServerOnline(InferenceInstance instance) {
        String engine = instance.getEngine() == null ? null : instance.getEngine().wire();
        if (!commandPort.isServerOnline(TenantContext.getTenantId(), engine)) {
            log.info("[SERVICE] no compatible runtime online endpoint={} engine={}; keep cold/creating",
                    instance.getId(), engine);
            return;
        }
        if (instance.getStatus() == InstanceStatus.CREATING) {
            instance.markDeploying();
            instanceRepository.update(instance);
        }
        assign(instance);
    }

    /**
     * 节点上线后重派 creating 实例。
     *
     * @param tenantId 租户 ID
     */
    @Transactional
    public void redispatchPending(long tenantId) {
        for (InferenceInstance instance : instanceRepository.findByStatus(InstanceStatus.CREATING)) {
            String engine = instance.getEngine() == null ? null : instance.getEngine().wire();
            if (!commandPort.isServerOnline(tenantId, engine)) {
                log.info("[SERVICE] pending endpoint={} engine={}; no compatible runtime",
                        instance.getId(), engine);
                continue;
            }
            instance.markDeploying();
            instanceRepository.update(instance);
            assign(instance);
        }
    }

    /** 当前租户是否有在线运行时。 */
    public boolean isServerOnline() {
        return commandPort.isServerOnline(TenantContext.getTenantId());
    }

    /**
     * 向运行时下发停止（手动释放显存/停止）。
     *
     * @param instance 实例
     * @param reason   原因
     */
    public void cancelRuntime(InferenceInstance instance, String reason) {
        commandPort.stopTask(instance.getId().toString(), instance.getNodeName(), reason);
    }

    /**
     * 节点离线把 deploying 实例置 failed。
     *
     * @param reason 原因
     */
    @Transactional
    public void failDeployingOnNodeOffline(String reason) {
        for (InferenceInstance instance : instanceRepository.findByStatus(InstanceStatus.DEPLOYING)) {
            instance.markFailed(reason);
            instanceRepository.update(instance);
        }
    }

    /**
     * 节点注册时对账：running/deploying/upgrading 实例若不在运行时上报的在途列表中，
     * 说明运行时已重启（端点丢失），置 failed 并给出明确原因，避免永久停留在 running。
     *
     * <p>只对账归属于当前节点（nodeName 相同）的实例，避免其他运行时注册时误伤。</p>
     *
     * @param runningTaskIds 运行时上报的在途任务 ID 集合
     * @param nodeId         节点 ID
     * @return 置为失败的实例数
     */
    @Transactional
    public int reconcileOnRegister(List<String> runningTaskIds, String nodeId) {
        Set<String> active = new HashSet<>(runningTaskIds == null ? List.of() : runningTaskIds);
        int failed = 0;
        for (InstanceStatus status : InstanceStatus.values()) {
            if (status != InstanceStatus.RUNNING && status != InstanceStatus.DEPLOYING
                    && status != InstanceStatus.UPGRADING && status != InstanceStatus.STOPPING) {
                continue;
            }
            for (InferenceInstance instance : instanceRepository.findByStatus(status)) {
                if (!nodeId.equals(instance.getNodeName())) {
                    continue;
                }
                if (!active.contains(String.valueOf(instance.getId()))) {
                    if (status == InstanceStatus.STOPPING) {
                        // 停止指令下发后 worker 重启，运行时已不存在该任务，直接收敛为 stopped。
                        instance.markStopped();
                    } else {
                        instance.markFailed("inference worker restarted on " + nodeId + ", endpoint lost");
                    }
                    instanceRepository.update(instance);
                    failed++;
                }
            }
        }
        if (failed > 0) {
            log.warn("[SERVICE] reconcileOnRegister node={} marked {} instance(s) failed", nodeId, failed);
        }
        return failed;
    }

    private void assign(InferenceInstance instance) {
        String engine = instance.getEngine() == null ? null : instance.getEngine().wire();
        java.util.List<String> nodes = commandPort.serverNodes(TenantContext.getTenantId(), engine);
        String node = nodes.stream()
                .filter(candidate -> instanceRepository.countActiveByNodeName(
                        candidate, instance.getId()) == 0)
                .findFirst()
                .orElse("");
        if (node.isBlank()) {
            throw new com.maas.common.core.exception.BizException(
                    com.maas.common.core.error.ErrorCode.INFERENCE_ENDPOINT_BUSY,
                    nodes.isEmpty() ? "无兼容 " + engine + " 引擎的在线推理 worker"
                            : "所有 " + engine + " 推理 worker 均已被端点占用");
        }
        instance.setNodeName(node);
        instanceRepository.update(instance);
        String modelUri;
        String adapterUri = null;
        String modelChecksum = null;
        String adapterChecksum = null;
        if (instance.getArtifactId() != null) {
            ArtifactCatalogClient.ArtifactInfo artifact =
                    artifactCatalogClient.requireArtifact(instance.getArtifactId());
            modelUri = artifact.storageUri();
            modelChecksum = artifact.checksum();
            // LoRA 适配器：基座取 base_model 的 modelUri，适配器取制品 storageUri
            if ("adapter".equalsIgnoreCase(artifact.artifactType()) && artifact.baseModelId() != null) {
                BaseModelCatalogClient.BaseModelInfo base =
                        baseModelCatalogClient.requireBaseModel(artifact.baseModelId());
                modelUri = base.storageUri();
                modelChecksum = base.checksum();
                adapterUri = artifact.storageUri();
                adapterChecksum = artifact.checksum();
            }
        } else {
            // 仅基模端点
            BaseModelCatalogClient.BaseModelInfo base =
                    baseModelCatalogClient.requireBaseModel(instance.getBaseModelId());
            modelUri = base.storageUri();
            modelChecksum = base.checksum();
        }
        // 端点覆盖优先；未配置时继承 runtime/global 策略。
        Integer idleOverride = InferConfig.idleTtlSeconds(instance.getConfigJson());
        double idleTtl = idleOverride != null ? idleOverride.doubleValue()
                : policyClient.runtimePolicy(
                com.maas.common.runtime.ws.WsRuntimeType.OLLAMA_WORKER.wireName()).idleTtlSeconds();
        ServeAssignment assignment = new ServeAssignment(
                instance.getId().toString(), instance.getId().toString(), node, modelUri,
                instance.getEngine().wire(), defaultPort, instance.getGpuCount(),
                instance.getConfigJson(), adapterUri, modelChecksum, adapterChecksum,
                instance.getLoraName(),
                instance.getPrecision(), instance.getDevice(), instance.getMaxLoras(),
                instance.getMaxLoraRank(), null, idleTtl,
                InferConfig.gpuMemoryUtil(instance.getConfigJson()),
                InferConfig.gpuMemoryMb(instance.getConfigJson()),
                InferConfig.maxModelLen(instance.getConfigJson()));
        commandPort.assignServe(assignment);
    }
}
