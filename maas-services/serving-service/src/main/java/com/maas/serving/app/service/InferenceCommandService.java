/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.serving.app.service;

import com.maas.common.core.error.ErrorCode;
import com.maas.common.core.exception.BizException;
import com.maas.serving.app.dto.InferenceCreateCmd;
import com.maas.serving.app.dto.InferenceUpdateCmd;
import com.maas.serving.app.support.InferConfig;
import com.maas.serving.app.support.InferenceCapabilityCatalog;
import com.maas.serving.domain.entity.InferenceInstance;
import com.maas.serving.domain.port.ArtifactCatalogClient;
import com.maas.serving.domain.repository.InferenceInstanceRepository;
import com.maas.serving.domain.vo.Engine;
import com.maas.serving.domain.vo.InstanceStatus;
import com.maas.serving.infrastructure.rpc.SchedulerPolicyClient;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Objects;

/**
 * 推理实例写服务（app 层）。
 *
 * <p>分层：app。创建时校验制品存在；停用与删除。</p>
 */
@Service
public class InferenceCommandService {

    private static final Logger log = LoggerFactory.getLogger(InferenceCommandService.class);

    private final InferenceInstanceRepository instanceRepository;
    private final ArtifactCatalogClient artifactCatalogClient;
    private final InferenceDispatchService dispatchService;
    private final SchedulerPolicyClient policyClient;
    private final com.maas.serving.app.support.InferenceEventPublisher eventPublisher;
    private final InferenceVersionService versionService;

    public InferenceCommandService(InferenceInstanceRepository instanceRepository,
                                   ArtifactCatalogClient artifactCatalogClient,
                                   InferenceDispatchService dispatchService,
                                   SchedulerPolicyClient policyClient,
                                   com.maas.serving.app.support.InferenceEventPublisher eventPublisher,
                                   InferenceVersionService versionService) {
        this.instanceRepository = instanceRepository;
        this.artifactCatalogClient = artifactCatalogClient;
        this.dispatchService = dispatchService;
        this.policyClient = policyClient;
        this.eventPublisher = eventPublisher;
        this.versionService = versionService;
    }

    /**
     * 创建推理实例（status=creating，有在线 server 时下发）。
     *
     * @param cmd 创建命令
     * @return 新建实例
     * @throws BizException 参数非法 40000；制品不存在 40400
     */
    @Transactional
    public CreateResult create(InferenceCreateCmd cmd) {
        // 同名幂等：运行/部署中复用；失败拒绝；参数变化拒绝。
        java.util.Optional<InferenceInstance> existing = instanceRepository.findByName(cmd.name());
        if (existing.isPresent()) {
            InferenceInstance old = existing.get();
            boolean sameBase = cmd.baseModelId() == null
                    || java.util.Objects.equals(cmd.baseModelId(), old.getBaseModelId());
            boolean sameArtifact = cmd.artifactId() == null
                    || java.util.Objects.equals(cmd.artifactId(), old.getArtifactId());
            if (!sameBase || !sameArtifact) {
                throw new BizException(ErrorCode.INVALID_PARAM,
                        "同名推理端点参数不同，请更换端点名称: " + cmd.name());
            }
            if (old.getStatus() == InstanceStatus.FAILED) {
                throw new BizException(ErrorCode.INVALID_PARAM,
                        "同名推理端点已失败，请删除或使用新名称: " + cmd.name());
            }
            return new CreateResult(old, null);
        }
        InferenceInstance instance = new InferenceInstance();
        instance.setName(cmd.name());
        Engine engine = cmd.engine() == null ? Engine.VLLM : cmd.engine();
        if (!InferenceCapabilityCatalog.isCreatable(engine)) {
            throw new BizException(ErrorCode.INVALID_PARAM,
                    "仅支持 " + String.join("/", InferenceCapabilityCatalog.creatableEngineWires()) + " 后端");
        }
        if (cmd.replicas() != null && cmd.replicas() > 1) {
            throw new BizException(ErrorCode.INVALID_PARAM, "M0a 仅支持 replicas=1");
        }
        boolean adapterArtifact = false;
        boolean ggufArtifact = false;
        if (cmd.artifactId() != null) {
            ArtifactCatalogClient.ArtifactInfo artifact = artifactCatalogClient.requireArtifact(cmd.artifactId());
            requireInferenceArtifact(artifact, cmd.baseModelId());
            adapterArtifact = isAdapter(artifact);
            ggufArtifact = isGguf(artifact);
            boolean quantizedSafetensors = isQuantizedSafetensors(artifact);
            boolean prunedSafetensors = isPrunedSafetensors(artifact);
            if (engine == Engine.LLAMA_CPP && !ggufArtifact) {
                throw new BizException(ErrorCode.INVALID_PARAM, "llama-cpp 仅支持 GGUF 制品");
            }
            if (engine == Engine.OLLAMA) {
                if (adapterArtifact || prunedSafetensors) {
                    throw new BizException(ErrorCode.INVALID_PARAM,
                            "Ollama 首版仅支持基模、merged、量化或 GGUF 制品，不支持 LoRA/剪枝制品");
                }
                if (!isMerged(artifact) && !ggufArtifact && !quantizedSafetensors) {
                    throw new BizException(ErrorCode.INVALID_PARAM,
                            "Ollama 首版仅支持基模、merged、量化或 GGUF 制品");
                }
            } else if (engine == Engine.VLLM && !adapterArtifact && !isMerged(artifact)
                    && !quantizedSafetensors && !prunedSafetensors) {
                throw new BizException(ErrorCode.INVALID_PARAM,
                        "vLLM 仅支持 LoRA、merged、量化或剪枝 safetensors 制品");
            }
            instance.setArtifactId(cmd.artifactId());
            instance.setBaseModelId(artifact.baseModelId());
        } else {
            if (cmd.baseModelId() == null) {
                throw new BizException(ErrorCode.INVALID_PARAM, "仅基模端点必须提供 baseModelId");
            }
            instance.setBaseModelId(cmd.baseModelId());
        }
        instance.setEngine(engine);
        instance.setPrecision(cmd.precision());
        instance.setDevice(cmd.device());
        instance.setMaxLoras(cmd.maxLoras() == null ? 1 : cmd.maxLoras());
        instance.setMaxLoraRank(cmd.maxLoraRank() == null ? 16 : cmd.maxLoraRank());
        instance.setLoraName(adapterArtifact ? cmd.loraName() : null);
        instance.setDeploymentType(cmd.deploymentType() == null || cmd.deploymentType().isBlank()
                ? "process" : cmd.deploymentType());
        instance.setOpenaiCompatible(true);
        instance.setAuthMode("api_key");
        instance.setReplicas(cmd.replicas() == null ? 1 : cmd.replicas());
        instance.setGpuType(cmd.gpuType());
        instance.setGpuCount(cmd.gpuCount());
        instance.setConfigJson(cmd.configJson());
        instance.setStatus(InstanceStatus.CREATING);
        String apiKey = com.maas.serving.app.support.ApiKeySupport.generate();
        instance.issueApiKey(com.maas.serving.app.support.ApiKeySupport.hash(apiKey),
                com.maas.serving.app.support.ApiKeySupport.prefix(apiKey));
        InferenceInstance saved = instanceRepository.save(instance);
        versionService.record(saved, "create");
        dispatchService.dispatchIfServerOnline(saved);
        return new CreateResult(saved, apiKey);
    }

    /** 创建结果（含一次性 API Key）。 */
    public record CreateResult(InferenceInstance instance, String apiKeyOnce) {
    }

    /**
     * 更新推理实例（PATCH 语义）：不可改字段校验；需重载字段仅在实例停止/失败时允许。
     *
     * @param id  实例 ID
     * @param cmd 更新命令（可空字段跳过）
     * @return 更新后的实例
     * @throws BizException 不存在 40400；改身份/运行中改重载字段 40000
     */
    @Transactional
    public InferenceInstance update(Long id, InferenceUpdateCmd cmd) {
        InferenceInstance instance = requireInstance(id);
        // 不可改：模型身份（基模 / LoRA 制品）
        if (cmd.baseModelId() != null && !cmd.baseModelId().equals(instance.getBaseModelId())) {
            throw new BizException(ErrorCode.INVALID_PARAM, "基模不可修改，请新建推理服务");
        }
        if (cmd.artifactId() != null && !cmd.artifactId().equals(instance.getArtifactId())) {
            throw new BizException(ErrorCode.INVALID_PARAM, "LoRA 制品不可修改，请新建推理服务");
        }
        boolean reload = applyReloadFields(instance, cmd);
        if (reload && !instance.isDeletable()) {
            throw new BizException(ErrorCode.INVALID_PARAM,
                    "请先停止或释放该实例，再修改后端/精度/设备/LoRA/显存等字段");
        }
        // 热更新：展示/副本等元数据
        if (hasText(cmd.name())) {
            instance.setName(cmd.name().trim());
        }
        if (cmd.deploymentType() != null) {
            instance.setDeploymentType(cmd.deploymentType());
        }
        if (cmd.replicas() != null) {
            if (cmd.replicas() > 1) {
                throw new BizException(ErrorCode.INVALID_PARAM, "M0a 仅支持 replicas=1");
            }
            instance.setReplicas(cmd.replicas());
        }
        if (cmd.gpuCount() != null) {
            instance.setGpuCount(cmd.gpuCount());
        }
        instanceRepository.update(instance);
        log.info("[SERVICE] update instance id={} reloadRequired={}", id, reload);
        eventPublisher.publish(instance);
        return instance;
    }

    /** 应用“需重载”字段，返回是否有变更。 */
    private boolean applyReloadFields(InferenceInstance instance, InferenceUpdateCmd cmd) {
        boolean reload = false;
        if (hasText(cmd.engine())) {
            Engine engine = parseEngine(cmd.engine());
            if (engine != instance.getEngine()) {
                instance.setEngine(engine);
                reload = true;
            }
        }
        if (cmd.precision() != null && !cmd.precision().equals(instance.getPrecision())) {
            instance.setPrecision(cmd.precision());
            reload = true;
        }
        if (cmd.device() != null && !cmd.device().equals(instance.getDevice())) {
            instance.setDevice(cmd.device());
            reload = true;
        }
        if (cmd.maxLoras() != null && !cmd.maxLoras().equals(instance.getMaxLoras())) {
            instance.setMaxLoras(cmd.maxLoras());
            reload = true;
        }
        if (cmd.maxLoraRank() != null && !cmd.maxLoraRank().equals(instance.getMaxLoraRank())) {
            instance.setMaxLoraRank(cmd.maxLoraRank());
            reload = true;
        }
        if (cmd.configJson() != null && !cmd.configJson().equals(instance.getConfigJson())) {
            reload = reload || reloadRelevantConfigChanged(instance.getConfigJson(), cmd.configJson());
            instance.setConfigJson(cmd.configJson());
        }
        return reload;
    }

    /** configJson 中显存/上下文/空闲 TTL 变化影响运行时加载。 */
    private static boolean reloadRelevantConfigChanged(String oldJson, String newJson) {
        return !Objects.equals(InferConfig.gpuMemoryUtil(oldJson), InferConfig.gpuMemoryUtil(newJson))
                || !Objects.equals(InferConfig.gpuMemoryMb(oldJson), InferConfig.gpuMemoryMb(newJson))
                || !Objects.equals(InferConfig.idleTtlSeconds(oldJson), InferConfig.idleTtlSeconds(newJson))
                || !Objects.equals(InferConfig.maxModelLen(oldJson), InferConfig.maxModelLen(newJson));
    }

    private static boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    private static Engine parseEngine(String wire) {
        try {
            return Engine.fromWire(wire);
        } catch (IllegalArgumentException ex) {
            throw new BizException(ErrorCode.INVALID_PARAM, "非法 engine: " + wire);
        }
    }

    /**
     * 停止实例。
     *
     * @param id 实例 ID
     * @return 更新后的实例
     * @throws BizException 不存在 40400；已停止/失败 40000
     */
    @Transactional
    public InferenceInstance stop(Long id) {
        InferenceInstance instance = requireInstance(id);
        if (instance.isDeletable()) {
            throw new BizException(ErrorCode.INVALID_PARAM, "实例已停止或失败");
        }
        if (instance.getStatus() == InstanceStatus.STOPPING) {
            return instance;   // 幂等：已在停止中
        }
        if (!dispatchService.isServerOnline()) {
            instance.markStopped();
            instanceRepository.update(instance);
            eventPublisher.publish(instance);
            return instance;   // 无运行时可直接视为已停止
        }
        instance.markStopping();
        instanceRepository.update(instance);
        dispatchService.cancelRuntime(instance, "stop");
        eventPublisher.publish(instance);
        return instance;
    }

    /**
     * 唤醒/启动 cold 端点（stopped/failed → creating 并下发）。
     *
     * @param id 实例 ID
     * @return 更新后的实例
     * @throws BizException 不存在 40400；运行中 40000
     */
    @Transactional
    public InferenceInstance wake(Long id) {
        InferenceInstance instance = requireInstance(id);
        if (instance.getStatus() == InstanceStatus.RUNNING
                || instance.getStatus() == InstanceStatus.DEPLOYING
                || instance.getStatus() == InstanceStatus.CREATING
                || instance.getStatus() == InstanceStatus.STOPPING) {
            throw new BizException(ErrorCode.INVALID_PARAM, "实例正在运行、部署或停止中");
        }
        requireWakeSlot(id);
        instance.markCreating();
        instanceRepository.update(instance);
        dispatchService.dispatchIfServerOnline(instance);
        eventPublisher.publish(instance);
        return instance;
    }

    /**
     * 校验并发冷启动上限（防止显存瞬间打满）。
     *
     * @param id 端点 ID
     * @throws BizException 超过上限 40000
     */
    private void requireWakeSlot(Long id) {
        SchedulerPolicyClient.Policy policy = policyClient.endpointPolicy(String.valueOf(id));
        int max = policy.maxConcurrentWakeups() <= 0 ? 2 : policy.maxConcurrentWakeups();
        int waking = instanceRepository.findByStatus(InstanceStatus.CREATING).size()
                + instanceRepository.findByStatus(InstanceStatus.DEPLOYING).size();
        if (waking >= max) {
            throw new BizException(ErrorCode.INVALID_PARAM,
                    "并发唤醒已达上限（" + max + "），请稍后重试");
        }
    }

    /**
     * 释放显存/停止端点（保留记录）：下发停止指令并置 stopped。
     *
     * @param id 实例 ID
     * @return 更新后的实例
     * @throws BizException 不存在 40400
     */
    @Transactional
    public InferenceInstance release(Long id) {
        InferenceInstance instance = requireInstance(id);
        if (instance.isDeletable()) {
            eventPublisher.publish(instance);
            return instance; // 已停止，幂等
        }
        if (!dispatchService.isServerOnline()) {
            instance.markStopped();
            instance.setErrorMessage("手动释放");
            instanceRepository.update(instance);
            eventPublisher.publish(instance);
            return instance;
        }
        dispatchService.cancelRuntime(instance, "manual release");
        instance.markStopping();
        instance.setErrorMessage("手动释放中");
        instanceRepository.update(instance);
        eventPublisher.publish(instance);
        return instance;
    }

    /**
     * 运行时上报任务消失（空闲卸载等）时置 stopped，实现 cold 语义（可唤醒）。
     *
     * @param id     实例 ID（等于下发 taskId）
     * @param nodeId 上报节点 ID
     * @return 是否发生了状态变更
     */
    @Transactional
    public boolean markColdIfRunning(Long id, String nodeId) {
        InferenceInstance instance = instanceRepository.findById(id).orElse(null);
        if (instance == null || instance.getStatus() != InstanceStatus.RUNNING) {
            return false;
        }
        if (nodeId != null && instance.getNodeName() != null && !nodeId.equals(instance.getNodeName())) {
            return false;
        }
        instance.markStopped();
        instance.setErrorMessage("空闲卸载（cold），可唤醒");
        instanceRepository.update(instance);
        log.info("[INFER COLD] instance stopped by unload id={} node={}", id, nodeId);
        return true;
    }

    /**
     * 删除实例（仅 stopped/failed）。
     *
     * @param id 实例 ID
     * @throws BizException 不存在 40400；未停止 40000
     */
    @Transactional
    public void delete(Long id) {
        InferenceInstance instance = requireInstance(id);
        if (!instance.isDeletable()) {
            throw new BizException(ErrorCode.INVALID_PARAM, "请先停止实例再删除");
        }
        instanceRepository.softDelete(id);
    }

    /**
     * 启动/重启实例（stopped/failed → creating 并下发）。
     *
     * @param id 实例 ID
     * @return 更新后的实例
     * @throws BizException 不存在 40400；运行中 40000
     */
    @Transactional
    public InferenceInstance start(Long id) {
        InferenceInstance instance = requireInstance(id);
        if (instance.getStatus() == InstanceStatus.RUNNING
                || instance.getStatus() == InstanceStatus.DEPLOYING
                || instance.getStatus() == InstanceStatus.CREATING
                || instance.getStatus() == InstanceStatus.STOPPING) {
            throw new BizException(ErrorCode.INVALID_PARAM, "实例正在运行、部署或停止中");
        }
        instance.markCreating();
        instanceRepository.update(instance);
        dispatchService.dispatchIfServerOnline(instance);
        eventPublisher.publish(instance);
        return instance;
    }

    /**
     * 加载/切换 LoRA 适配器（M0：更新绑定后重启加载）。
     *
     * @param id        实例 ID
     * @param artifactId LoRA 制品 ID
     * @param loraName  LoRA 名称，可空（取制品名）
     * @return 更新后的实例
     * @throws BizException 不存在 40400；制品非法 40000
     */
    @Transactional
    public InferenceInstance loadLora(Long id, Long artifactId, String loraName) {
        InferenceInstance instance = requireInstance(id);
        ArtifactCatalogClient.ArtifactInfo artifact = artifactCatalogClient.requireArtifact(artifactId);
        requireLoraArtifact(artifact, instance.getBaseModelId());
        String name = (loraName == null || loraName.isBlank()) ? artifact.name() : loraName;
        instance.assignLora(artifactId, name);
        instanceRepository.update(instance);
        versionService.record(instance, "load_lora");
        dispatchService.dispatchIfServerOnline(instance);
        eventPublisher.publish(instance);
        return instance;
    }

    /**
     * 卸载 LoRA（回退基模）并重启加载。
     *
     * @param id 实例 ID
     * @return 更新后的实例
     * @throws BizException 不存在 40400
     */
    @Transactional
    public InferenceInstance unloadLora(Long id) {
        InferenceInstance instance = requireInstance(id);
        instance.assignLora(null, null);
        instanceRepository.update(instance);
        versionService.record(instance, "unload_lora");
        dispatchService.dispatchIfServerOnline(instance);
        eventPublisher.publish(instance);
        return instance;
    }

    /**
     * 校验创建端点可用的制品（LoRA 适配器或 merged）且与基模匹配。
     *
     * @param artifact    制品信息
     * @param baseModelId 期望基模 ID，可空
     * @throws BizException 校验不通过 40000
     */
    private void requireInferenceArtifact(ArtifactCatalogClient.ArtifactInfo artifact, Long baseModelId) {
        boolean adapter = "lora".equalsIgnoreCase(artifact.mode())
                || "adapter".equalsIgnoreCase(artifact.artifactType());
        boolean merged = isMerged(artifact);
        boolean gguf = isGguf(artifact);
        boolean quantized = isQuantizedSafetensors(artifact);
        boolean pruned = isPrunedSafetensors(artifact);
        if (!adapter && !merged && !gguf && !quantized && !pruned) {
            throw new BizException(ErrorCode.INVALID_PARAM,
                    "仅支持 LoRA、merged、GGUF、量化或剪枝 safetensors 制品: " + artifact.id());
        }
        if (adapter && artifact.baseModelId() == null) {
            throw new BizException(ErrorCode.INVALID_PARAM,
                    "LoRA 制品缺少基模标识: " + artifact.id());
        }
        if (baseModelId != null && artifact.baseModelId() != null
                && !baseModelId.equals(artifact.baseModelId())) {
            throw new BizException(ErrorCode.INVALID_PARAM,
                    "制品基模不匹配: 期望 " + baseModelId + "，实际 " + artifact.baseModelId());
        }
    }

    /** 制品是否为 LoRA 适配器（adapter/lora）。 */
    private boolean isAdapter(ArtifactCatalogClient.ArtifactInfo artifact) {
        return "lora".equalsIgnoreCase(artifact.mode())
                || "adapter".equalsIgnoreCase(artifact.artifactType());
    }

    /** 制品是否为 merged safetensors。 */
    private boolean isMerged(ArtifactCatalogClient.ArtifactInfo artifact) {
        return "merged".equalsIgnoreCase(artifact.artifactType());
    }

    /** 制品是否为量化 safetensors（quantized + format=safetensors）。 */
    private boolean isQuantizedSafetensors(ArtifactCatalogClient.ArtifactInfo artifact) {
        return "quantized".equalsIgnoreCase(artifact.artifactType())
                && "safetensors".equalsIgnoreCase(artifact.format());
    }

    /** 制品是否为剪枝 safetensors（pruned + format=safetensors）。 */
    private boolean isPrunedSafetensors(ArtifactCatalogClient.ArtifactInfo artifact) {
        return "pruned".equalsIgnoreCase(artifact.artifactType())
                && "safetensors".equalsIgnoreCase(artifact.format());
    }

    /** 制品是否为 GGUF（quantized/base_copy + format=gguf）。 */
    private boolean isGguf(ArtifactCatalogClient.ArtifactInfo artifact) {
        String type = artifact.artifactType() == null ? "" : artifact.artifactType();
        boolean quantized = "quantized".equalsIgnoreCase(type)
                || "base_copy".equalsIgnoreCase(type)
                || "merged".equalsIgnoreCase(type);
        return quantized && "gguf".equalsIgnoreCase(artifact.format());
    }

    /**
     * 校验制品为 LoRA 且与基模匹配（动态加载/卸载）。
     *
     * @param artifact    制品信息
     * @param baseModelId 期望基模 ID，可空
     * @throws BizException 校验不通过 40000
     */
    private void requireLoraArtifact(ArtifactCatalogClient.ArtifactInfo artifact, Long baseModelId) {
        boolean lora = "lora".equalsIgnoreCase(artifact.mode())
                || "adapter".equalsIgnoreCase(artifact.artifactType());
        if (!lora) {
            throw new BizException(ErrorCode.INVALID_PARAM, "制品非 LoRA 适配器: " + artifact.id());
        }
        if (artifact.baseModelId() == null) {
            throw new BizException(ErrorCode.INVALID_PARAM, "LoRA 制品缺少基模标识: " + artifact.id());
        }
        if (baseModelId != null && artifact.baseModelId() != null
                && !baseModelId.equals(artifact.baseModelId())) {
            throw new BizException(ErrorCode.INVALID_PARAM,
                    "LoRA 制品基模不匹配: 期望 " + baseModelId + "，实际 " + artifact.baseModelId());
        }
    }

    /**
     * 同端点版本回滚：仅 STOPPED/FAILED；切换 artifact 后保持 STOPPED。
     *
     * @param id         端点 ID
     * @param artifactId 目标 artifact ID
     * @return 更新后的实例
     */
    @Transactional
    public InferenceInstance rollback(Long id, Long artifactId) {
        InferenceInstance instance = requireInstance(id);
        if (instance.getStatus() != InstanceStatus.STOPPED
                && instance.getStatus() != InstanceStatus.FAILED) {
            throw new BizException(ErrorCode.INVALID_PARAM, "仅 stopped/failed 端点可回滚");
        }
        ArtifactCatalogClient.ArtifactInfo artifact = artifactCatalogClient.requireArtifact(artifactId);
        Long baseModelId = instance.getBaseModelId();
        if (baseModelId != null && artifact.baseModelId() != null
                && !baseModelId.equals(artifact.baseModelId())) {
            throw new BizException(ErrorCode.INVALID_PARAM,
                    "目标制品基模不匹配: 期望 " + baseModelId + "，实际 " + artifact.baseModelId());
        }
        instance.setArtifactId(artifactId);
        if ("adapter".equalsIgnoreCase(artifact.artifactType())) {
            instance.setLoraName(artifact.name());
        } else {
            instance.setLoraName(null);
        }
        instance.markStopped();
        instanceRepository.update(instance);
        versionService.record(instance, "rollback");
        eventPublisher.publish(instance);
        log.info("[SERVICE] rollback endpoint={} artifact={}", id, artifactId);
        return instance;
    }

    /**
     * 开启临时免密调试。
     *
     * @param id      端点 ID
     * @param minutes 有效分钟数
     * @return 更新后的实例
     */
    @Transactional
    public InferenceInstance disableAuth(Long id, int minutes) {
        if (minutes < 1 || minutes > 1440) {
            throw new BizException(ErrorCode.INVALID_PARAM, "免密时长需在 1~1440 分钟");
        }
        InferenceInstance instance = requireInstance(id);
        instance.disableAuth(java.time.OffsetDateTime.now().plusMinutes(minutes));
        instanceRepository.update(instance);
        eventPublisher.publish(instance);
        log.warn("[SERVICE] temporary no-auth enabled endpoint={} minutes={}", id, minutes);
        return instance;
    }

    /**
     * 恢复 API Key 鉴权。
     *
     * @param id 端点 ID
     * @return 更新后的实例
     */
    @Transactional
    public InferenceInstance enableAuth(Long id) {
        InferenceInstance instance = requireInstance(id);
        instance.enableAuth();
        instanceRepository.update(instance);
        eventPublisher.publish(instance);
        log.info("[SERVICE] auth restored endpoint={}", id);
        return instance;
    }

    /** 生成新 API Key；旧 Key 立即失效。 */
    @Transactional
    public String rotateApiKey(Long id) {
        InferenceInstance instance = requireInstance(id);
        String key = com.maas.serving.app.support.ApiKeySupport.generate();
        instance.issueApiKey(com.maas.serving.app.support.ApiKeySupport.hash(key),
                com.maas.serving.app.support.ApiKeySupport.prefix(key));
        instanceRepository.update(instance);
        eventPublisher.publish(instance);
        return key;
    }

    /** 撤销 API Key。 */
    @Transactional
    public InferenceInstance revokeApiKey(Long id) {
        InferenceInstance instance = requireInstance(id);
        instance.revokeApiKey();
        instanceRepository.update(instance);
        eventPublisher.publish(instance);
        return instance;
    }

    /** 校验端点 API Key。 */
    public boolean verifyApiKey(Long id, String rawKey) {
        InferenceInstance instance = instanceRepository.findById(id).orElse(null);
        if (instance == null || instance.getApiKeyRevokedAt() != null) {
            return false;
        }
        return com.maas.serving.app.support.ApiKeySupport.matches(rawKey, instance.getApiKeyHash());
    }

    private InferenceInstance requireInstance(Long id) {
        return instanceRepository.findById(id)
                .orElseThrow(() -> new BizException(ErrorCode.INFERENCE_ENDPOINT_NOT_FOUND, "推理实例不存在"));
    }
}
