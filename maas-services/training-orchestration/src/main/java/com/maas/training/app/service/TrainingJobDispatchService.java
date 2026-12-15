/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.training.app.service;

import com.maas.common.core.tenant.TenantContext;
import com.maas.training.domain.entity.TrainingJob;
import com.maas.training.domain.port.CatalogClient;
import com.maas.training.domain.port.TrainingCommandPort;
import com.maas.training.domain.repository.TrainingJobRepository;
import com.maas.training.domain.vo.JobStatus;
import com.maas.training.domain.vo.TrainingTaskAssignment;
import com.maas.training.infrastructure.rpc.NodeJobClient;
import com.maas.common.core.tenant.TenantContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 训练任务下发服务（app 层）。
 *
 * <p>分层：app。编排「选节点 → 组装 trainSpec → 下发」；无在线 trainer 时任务保持 pending，
 * 待 NODE_REGISTER 重派。</p>
 */
@Service
public class TrainingJobDispatchService {

    private static final Logger log = LoggerFactory.getLogger(TrainingJobDispatchService.class);

    private final TrainingJobRepository jobRepository;
    private final CatalogClient catalogClient;
    private final TrainingCommandPort trainingCommandPort;
    private final NodeJobClient nodeJobClient;
    private final TrainerRecipeService trainerRecipeService;
    private final String artifactBucket;
    private final String artifactPrefix;
    private final int masterPort;
    private final com.maas.training.app.support.OutputPrefixResolver outputPrefixResolver;

    /** 准入：管理面保留 CPU 核数。 */
    @Value("${maas.training.admission.control-cpu:8}")
    private long admissionControlCpu = 8;
    /** 准入：管理面保留内存 MiB。 */
    @Value("${maas.training.admission.control-memory-mib:16384}")
    private long admissionControlMemoryMib = 16384;
    /** 准入：最小可用磁盘 MiB。 */
    @Value("${maas.training.admission.disk-min-free-mib:51200}")
    private long admissionDiskMinFreeMib = 51200;

    /** 最近一次准入决策（内存，供 API/UI 展示；重启丢失）。 */
    private final java.util.Map<Long, AdmissionDecision> admissionDecisions = new java.util.concurrent.ConcurrentHashMap<>();

    /** 准入决策视图。 */
    public record AdmissionDecision(Long jobId, String nodeId, String decision,
                                    String reason, String detail, java.time.OffsetDateTime at) {
    }

    /** 准入阈值视图。 */
    public record AdmissionPolicy(long controlCpu, long controlMemoryMib, long diskMinFreeMib) {
    }

    /** 当前准入阈值。 */
    public AdmissionPolicy admissionPolicy() {
        return new AdmissionPolicy(admissionControlCpu, admissionControlMemoryMib, admissionDiskMinFreeMib);
    }

    public TrainingJobDispatchService(TrainingJobRepository jobRepository,
                                      CatalogClient catalogClient,
                                      TrainingCommandPort trainingCommandPort,
                                      NodeJobClient nodeJobClient,
                                      TrainerRecipeService trainerRecipeService,
                                      @Value("${maas.storage.artifact-bucket:maas-artifacts}") String artifactBucket,
                                      @Value("${maas.storage.artifact-prefix:training}") String artifactPrefix,
                                      @Value("${maas.training.master-port:29500}") int masterPort,
                                      com.maas.training.app.support.OutputPrefixResolver outputPrefixResolver) {
        this.jobRepository = jobRepository;
        this.catalogClient = catalogClient;
        this.trainingCommandPort = trainingCommandPort;
        this.nodeJobClient = nodeJobClient;
        this.trainerRecipeService = trainerRecipeService;
        this.artifactBucket = artifactBucket;
        this.artifactPrefix = artifactPrefix;
        this.masterPort = masterPort;
        this.outputPrefixResolver = outputPrefixResolver;
    }

    /**
     * 有在线 trainer 时把任务置 queued 并下发；否则保持 pending。
     *
     * @param job 任务
     */
    @Transactional
    public void dispatchIfTrainerOnline(TrainingJob job) {
        if (!nodeJobClient.containerized()
                && !trainingCommandPort.isTrainerOnline(TenantContext.getTenantId())) {
            return;
        }
        if (job.getStatus() == JobStatus.PENDING) {
            job.markQueued();
            jobRepository.update(job);
        }
        assign(job);
    }

    /**
     * 节点上线后重派当前租户所有 pending 任务。
     *
     * @param tenantId 租户 ID（仅日志）
     */
    @Transactional
    public void redispatchPending(long tenantId) {
        for (TrainingJob job : jobRepository.findByStatus(JobStatus.PENDING)) {
            job.markQueued();
            jobRepository.update(job);
            assign(job);
        }
    }

    /**
     * 扫描 queued 任务并尝试派发（GPU 槽位空闲后自动推进）。
     *
     * @param tenantId 租户 ID
     */
    @Transactional
    public void dispatchQueued(long tenantId) {
        if (!nodeJobClient.containerized()
                && !trainingCommandPort.isTrainerOnline(tenantId)) {
            return;
        }
        for (TrainingJob job : jobRepository.findByStatus(JobStatus.QUEUED)) {
            try {
                assign(job);
            } catch (Exception ex) {  // noqa: BLE001 - 单任务失败不影响其余
                log.warn("[TRAIN DISPATCH] queued dispatch failed job={}: {}",
                        job.getId(), ex.getMessage());
            }
        }
    }

    /**
     * 节点离线：在途 running 任务置 failed，允许重试。
     *
     * @param reason 失败原因
     */
    @Transactional
    public void failRunningOnNodeOffline(String reason) {
        if (nodeJobClient.containerized()) {
            return;   // 容器化任务由 node-agent 跟踪，WS 运行时离线不适用
        }
        for (TrainingJob job : jobRepository.findByStatus(JobStatus.RUNNING)) {
            job.markFailed(reason);
            jobRepository.update(job);
        }
    }

    /**
     * 节点注册时对账：running 任务若不在运行时上报的在途列表中，说明运行时已重启（任务丢失），
     * 置 failed 并给出明确原因，避免任务永久停留在 running。
     *
     * <p>M0 假设单运行时节点；多节点时需按节点归属收敛（TODO）。</p>
     *
     * @param runningTaskIds 运行时上报的在途任务 ID 集合
     * @param nodeId         节点 ID
     * @return 置为失败的任务数
     */
    @Transactional
    public int reconcileOnRegister(List<String> runningTaskIds, String nodeId) {
        if (nodeJobClient.containerized()) {
            return 0;   // 容器化任务不在 WS 运行时在途列表中，跳过对账
        }
        Set<String> active = new HashSet<>(runningTaskIds == null ? List.of() : runningTaskIds);
        int failed = 0;
        for (TrainingJob job : jobRepository.findByStatus(JobStatus.RUNNING)) {
            if (!active.contains(String.valueOf(job.getId()))) {
                job.markFailed("trainer restarted on " + nodeId + ", task lost");
                jobRepository.update(job);
                failed++;
            }
        }
        if (failed > 0) {
            log.warn("[SERVICE] reconcileOnRegister node={} marked {} running job(s) failed", nodeId, failed);
        }
        return failed;
    }

    /** 组装并下发 trainSpec。 */
    private void assign(TrainingJob job) {
        if (nodeJobClient.containerized()) {
            int gpuCount = job.getGpuCount() == null ? 0 : job.getGpuCount();
            if (gpuCount > 0 && gpuSlotBusy(job)) {
                recordDecision(job, "QUEUED", "gpu-slot-busy", "目标节点已有 GPU 作业运行");
                log.info("[TRAIN DISPATCH] gpu slot busy job={}, keep queued", job.getId());
                return;
            }
            if (!nodeAdmissionOk(job, gpuCount)) {
                return;
            }
            // F9：容器化派发同样校验引用可用；按 trainers.yaml 渲染作业 spec
            CatalogClient.CatalogItem baseModel = catalogClient.requireBaseModel(job.getBaseModelId());
            CatalogClient.CatalogItem dataset = catalogClient.requireDataset(job.getDatasetId());
            String method = job.getMethod() == null ? "lora" : job.getMethod().wire();
            String modelUri = baseModel.storageUri();
            if (modelUri == null || modelUri.isBlank()) {
                throw new com.maas.common.core.exception.BizException(
                        com.maas.common.core.error.ErrorCode.INVALID_PARAM,
                        "基座模型未就绪（无存储 URI），请先完成模型拉取: " + baseModel.name());
            }
            String datasetUri = resolveSplitUri(job.getDatasetId(), job.getTrainSplit(),
                    job.getDatasetId(), job.getTrainSubsetId());
            String outputUri = buildOutputUri(job);
            int nodeCount = job.getNodeCount() == null ? 1 : job.getNodeCount();
            // 能力门控（方法 + 模态）：不匹配即拒绝（错误码单源）
            java.util.List<String> dsMods = (dataset != null && dataset.modality() != null
                    && !dataset.modality().isBlank()) ? java.util.List.of(dataset.modality()) : null;
            trainerRecipeService.assertJobCapability(method, job.getTrainerId(), baseModel.modality(), dsMods);
            job.markRunning();
            job.setContainerized(true);
            if (nodeCount <= 1) {
                String target = job.getTargetNodeId();
                String vendor = "";
                String nodeId;
                if (target != null && !target.isBlank()) {
                    nodeId = target;
                    vendor = nodeJobClient.vendorOf(target);
                } else {
                    var candidates = nodeJobClient.candidates(20, job.getGpuType());
                    if (candidates.isEmpty()) {
                        throw new com.maas.common.core.exception.BizException(
                                com.maas.common.core.error.ErrorCode.TRAINING_NO_ONLINE_NODE, "无在线节点可运行作业");
                    }
                    boolean jetsonRequested = job.getImageOverride() != null
                            && job.getImageOverride().toLowerCase().contains("jetson");
                    var chosen = candidates.stream()
                            .sorted(java.util.Comparator.comparingInt(
                                    item -> nodeScore(item, jetsonRequested)))
                            .findFirst().orElse(candidates.get(0));
                    nodeId = chosen.nodeId();
                    vendor = chosen.vendor();
                }
                String arch = nodeJobClient.archOf(nodeId);
                String imageVendor = imageVendor(vendor, arch);
                String valUri = resolveSplitUri(job.getDatasetId(), job.getValidationSplit(),
                        job.getValidationDatasetId(), job.getValidationSubsetId());
                String testUri = resolveSplitUri(job.getDatasetId(), job.getTestSplit(),
                        job.getTestDatasetId(), job.getTestSubsetId());
                java.util.Map<String, Object> spec = trainerRecipeService.buildSpec(
                        method, modelUri, datasetUri, outputUri, job.getConfigJson(), gpuCount,
                        null, job.getTrainerId(), job.getCheckpointPath(), imageVendor, job.getImageOverride(),
                        String.valueOf(job.getId()), TenantContext.getTenantId(), arch, valUri, testUri, job.getBackend());
                job.setRuntimeImage((String) spec.get("image"));
                log.info("[TRAIN DISPATCH] image resolved jobId={} node={} vendor={} arch={} image={} source={}",
                        job.getId(), nodeId, imageVendor, arch, spec.get("image"), spec.get("imageSource"));
                job.setEngineJobId(nodeJobClient.startOn(job, spec, nodeId));
            } else {
                String valUri = resolveSplitUri(job.getDatasetId(), job.getValidationSplit(),
                        job.getValidationDatasetId(), job.getValidationSubsetId());
                String testUri = resolveSplitUri(job.getDatasetId(), job.getTestSplit(),
                        job.getTestDatasetId(), job.getTestSubsetId());
                dispatchMultiNode(job, method, modelUri, datasetUri, outputUri, gpuCount, nodeCount, valUri, testUri);
            }
            jobRepository.update(job);
            return;
        }
        CatalogClient.CatalogItem baseModel = catalogClient.requireBaseModel(job.getBaseModelId());
        CatalogClient.CatalogItem dataset = catalogClient.requireDataset(job.getDatasetId());
        String modelUri = resolveModelUri(job, baseModel.storageUri());
        String trainUri = resolveSplitUri(job.getDatasetId(), job.getTrainSplit(),
                job.getDatasetId(), job.getTrainSubsetId());
        String valUri = resolveSplitUri(job.getDatasetId(), job.getValidationSplit(),
                job.getValidationDatasetId(), job.getValidationSubsetId());
        String testUri = resolveSplitUri(job.getDatasetId(), job.getTestSplit(),
                job.getTestDatasetId(), job.getTestSubsetId());
        TrainingTaskAssignment assignment = new TrainingTaskAssignment(
                job.getId().toString(), modelUri, trainUri,
                job.getMethod().wire(), job.getConfigJson(),
                buildOutputUri(job), job.getGpuCount(),
                job.getBaseModelVariant(), valUri, testUri, job.getOutputName(), job.getOutputPath());
        trainingCommandPort.assignTrainTask(assignment);
    }

    /**
     * 节点资源准入：CPU/内存按“总量 - 管理面保留 - 活跃作业声明”判断；磁盘按心跳可用空间判断。
     *
     * <p>M0 仅对显式目标节点生效；自动选节点在 P1 收敛。PSI 暂未接入。</p>
     *
     * @param job     待派发任务
     * @param gpuCount GPU 数
     * @return true=允许派发
     */
    private boolean nodeAdmissionOk(TrainingJob job, int gpuCount) {
        String nodeId = job.getTargetNodeId();
        if (nodeId == null || nodeId.isBlank()) {
            return true;
        }
        NodeJobClient.NodeCapacity capacity = nodeJobClient.capacityOf(nodeId);
        if (capacity == null) {
            return true;   // 能力未上报时 fail-open，避免旧节点全部卡死
        }
        long reqCpu;
        long reqMemory;
        try {
            java.util.Map<String, Object> req = trainerRecipeService.resourcesOf(
                    job.getMethod() == null ? null : job.getMethod().wire(),
                    job.getTrainerId(), gpuCount);
            reqCpu = number(req.get("cpu"));
            reqMemory = number(req.get("memory"));
        } catch (Exception ex) {  // noqa: BLE001 - 配方缺失不阻断（由后续能力门控负责）
            log.debug("[TRAIN ADMISSION] resource lookup failed job={}: {}", job.getId(), ex.getMessage());
            return true;
        }
        long[] used = activeResourcesOnNode(job, nodeId);
        long usedCpu = used[0];
        long usedMemory = used[1];
        long totalCpu = capacity.cpuCores() == null ? 0 : capacity.cpuCores();
        long totalMemory = capacity.memoryMiB() == null ? 0 : capacity.memoryMiB();
        long availableCpu = totalCpu == 0 ? Long.MAX_VALUE
                : totalCpu - admissionControlCpu - usedCpu;
        long availableMemory = totalMemory == 0 ? Long.MAX_VALUE
                : totalMemory - admissionControlMemoryMib - usedMemory;
        boolean cpuOk = reqCpu <= availableCpu;
        boolean memOk = reqMemory <= availableMemory;
        boolean diskOk = capacity.diskFreeMiB() == null
                || capacity.diskFreeMiB() >= admissionDiskMinFreeMib;
        if (!cpuOk || !memOk || !diskOk) {
            recordDecision(job, "QUEUED", "node-admission",
                    "cpu=" + reqCpu + "/" + availableCpu + " mem=" + reqMemory + "/" + availableMemory
                            + " diskFreeMiB=" + capacity.diskFreeMiB());
            log.info("[TRAIN ADMISSION] node={} job={} rejected/queued cpu={}/{} mem={}/{} diskFree={} reason=cpu:{} mem:{} disk:{}",
                    nodeId, job.getId(), reqCpu, availableCpu, reqMemory, availableMemory,
                    capacity.diskFreeMiB(), cpuOk, memOk, diskOk);
            return false;
        }
        recordDecision(job, "ADMITTED", "ok", "");
        return true;
    }

    /** 目标节点活跃作业已声明的 CPU/内存（running + freeze paused）。 */
    private long[] activeResourcesOnNode(TrainingJob current, String nodeId) {
        long usedCpu = 0;
        long usedMemory = 0;
        java.util.List<TrainingJob> active = new java.util.ArrayList<>();
        java.util.List<TrainingJob> running = jobRepository.findByStatus(JobStatus.RUNNING);
        if (running != null) {
            active.addAll(running);
        }
        java.util.List<TrainingJob> paused = jobRepository.findByStatus(JobStatus.PAUSED);
        if (paused != null) {
            paused.stream().filter(j -> "freeze".equalsIgnoreCase(j.getPauseMode())).forEach(active::add);
        }
        for (TrainingJob other : active) {
            if (other.getId() != null && other.getId().equals(current.getId())) {
                continue;
            }
            String target = other.getTargetNodeId();
            if (target != null && !target.isBlank() && !target.equals(nodeId)) {
                continue;
            }
            try {
                java.util.Map<String, Object> req = trainerRecipeService.resourcesOf(
                        other.getMethod() == null ? null : other.getMethod().wire(),
                        other.getTrainerId(), other.getGpuCount() == null ? 0 : other.getGpuCount());
                usedCpu += number(req.get("cpu"));
                usedMemory += number(req.get("memory"));
            } catch (Exception ignored) {  // noqa: BLE001
                // 配方缺失时按 0 计，避免准入线程异常
            }
        }
        return new long[]{usedCpu, usedMemory};
    }

    /** Map 数值转 long（空值按 0）。 */
    private static long number(Object value) {
        return value instanceof Number n ? n.longValue() : 0L;
    }

    /** 记录准入决策（内存）。 */
    private void recordDecision(TrainingJob job, String decision, String reason, String detail) {
        admissionDecisions.put(job.getId(), new AdmissionDecision(job.getId(),
                job.getTargetNodeId(), decision, reason, detail, java.time.OffsetDateTime.now()));
    }

    /** 查询最近一次准入决策。 */
    public AdmissionDecision admissionDecision(Long jobId) {
        return jobId == null ? null : admissionDecisions.get(jobId);
    }

    /**
     * 单 GPU 槽位检查：同一目标节点已有 GPU 作业运行时，当前任务保持 queued。
     *
     * <p>M0 单节点；未指定目标节点时按全局 GPU 作业判断。P1 多节点再收敛到节点级槽位。</p>
     *
     * @param job 待派发任务
     * @return true=GPU 槽位被占用
     */
    private boolean gpuSlotBusy(TrainingJob job) {
        String target = job.getTargetNodeId();
        java.util.List<TrainingJob> active = new java.util.ArrayList<>();
        java.util.List<TrainingJob> running = jobRepository.findByStatus(JobStatus.RUNNING);
        if (running != null) {
            active.addAll(running);
        }
        java.util.List<TrainingJob> paused = jobRepository.findByStatus(JobStatus.PAUSED);
        if (paused != null) {
            // checkpoint 模式暂停会释放 GPU；仅 freeze 保持容器/GPU 占用。
            paused.stream()
                    .filter(j -> "freeze".equalsIgnoreCase(j.getPauseMode()))
                    .forEach(active::add);
        }
        if (active.isEmpty()) {
            return false;
        }
        return active.stream()
                .filter(other -> other.getId() == null || !other.getId().equals(job.getId()))
                .filter(other -> other.getGpuCount() != null && other.getGpuCount() > 0)
                .anyMatch(other -> target == null || target.isBlank()
                        || other.getTargetNodeId() == null || other.getTargetNodeId().isBlank()
                        || target.equals(other.getTargetNodeId()));
    }

    /**
     * 运行时镜像厂商键：Jetson（nvidia + arm64）映射为独立后端 `cuda-jetson`，避免误用通用 cuda-amd64。
     *
     * @param vendor 节点厂商（nvidia/amd/…）
     * @param arch   节点架构（amd64/arm64/aarch64）
     * @return 镜像解析用厂商键
     */
    /**
     * 自动选节点评分：显式 Jetson 镜像优先 Jetson；否则优先非 Jetson 节点，
     * 避免通用模型被自动调度到 edge 运行时。
     */
    private static int nodeScore(NodeJobClient.NodeCandidate candidate, boolean jetsonRequested) {
        String vendor = candidate.vendor() == null ? "" : candidate.vendor();
        String arch = candidate.architecture() == null ? "" : candidate.architecture().toLowerCase();
        boolean jetson = "nvidia".equalsIgnoreCase(vendor)
                && (arch.contains("arm") || arch.contains("aarch64"));
        if (jetsonRequested) {
            return jetson ? 0 : 1;
        }
        return jetson ? 1 : 0;
    }

    private static String imageVendor(String vendor, String arch) {
        if (vendor == null) {
            return "";
        }
        if ("nvidia".equalsIgnoreCase(vendor) && arch != null) {
            String a = arch.toLowerCase();
            if (a.contains("arm64") || a.contains("aarch64")) {
                return "cuda-jetson";
            }
        }
        return vendor;
    }

    /** 模型 URI：指定变体时用变体存储前缀，否则基模 URI。 */
    private String resolveModelUri(com.maas.training.domain.entity.TrainingJob job, String baseModelUri) {
        String variant = job.getBaseModelVariant();
        if (variant != null && !variant.isBlank()) {
            CatalogClient.CatalogItem v = catalogClient.requireVariant(job.getBaseModelId(), variant);
            if (v != null && v.storageUri() != null && !v.storageUri().isBlank()) {
                return v.storageUri();
            }
        }
        return baseModelUri;
    }

    /** 数据集/子集 ID → 存储前缀：优先子集物化前缀，缺省回退整份数据集（可空）。 */
    /** 训练版本 split 优先；否则走旧 subset/整份数据集。 */
    private String resolveSplitUri(Long trainingVersionId, String split,
                                   Long legacyDatasetId, Long subsetId) {
        if (split != null && !split.isBlank()) {
            return catalogClient.requireTrainingSplit(trainingVersionId, split).uri();
        }
        return resolveDatasetUri(legacyDatasetId, subsetId);
    }

    private String resolveDatasetUri(Long datasetId, Long subsetId) {
        if (subsetId != null) {
            CatalogClient.CatalogItem subset = catalogClient.requireDatasetSubset(datasetId, subsetId);
            if (subset != null && subset.storageUri() != null && !subset.storageUri().isBlank()) {
                return subset.storageUri();
            }
        }
        if (datasetId == null) {
            return null;
        }
        return catalogClient.requireDataset(datasetId).storageUri();
    }

    /**
     * 多机编排：选 N 节点，按 rank 逐节点下发（torchrun rendezvous）。
     *
     * @param job        任务
     * @param method     方法
     * @param modelUri   基模 URI
     * @param datasetUri 数据集 URI
     * @param outputUri  产物前缀
     * @param gpuCount   每节点 GPU 数
     * @param nodeCount  节点数
     * @param valUri     验证集 URI（可空）
     * @param testUri    测试集 URI（可空）
     */
    private void dispatchMultiNode(TrainingJob job, String method, String modelUri, String datasetUri,
                                   String outputUri, int gpuCount, int nodeCount,
                                   String valUri, String testUri) {
        var candidates = nodeJobClient.candidates(nodeCount, job.getGpuType());
        if (candidates.size() < nodeCount) {
            throw new com.maas.common.core.exception.BizException(
                    com.maas.common.core.error.ErrorCode.TRAINING_NO_ONLINE_NODE,
                    "在线节点不足：需要 " + nodeCount + "，可用 " + candidates.size());
        }
        String masterAddr = candidates.get(0).address();
        java.util.List<String> nodeIds = new java.util.ArrayList<>();
        java.util.List<String> images = new java.util.ArrayList<>();
        for (int rank = 0; rank < nodeCount; rank++) {
            TrainerRecipeService.MultiNode multiNode =
                    new TrainerRecipeService.MultiNode(nodeCount, rank, masterAddr, masterPort);
            java.util.Map<String, Object> spec = trainerRecipeService.buildSpec(
                    method, modelUri, datasetUri, outputUri, job.getConfigJson(), gpuCount,
                    multiNode, job.getTrainerId(), job.getCheckpointPath(),
                    imageVendor(candidates.get(rank).vendor(), candidates.get(rank).architecture()),
                    job.getImageOverride(),
                    String.valueOf(job.getId()), TenantContext.getTenantId(),
                    candidates.get(rank).architecture(), valUri, testUri, job.getBackend());
            images.add(String.valueOf(spec.get("image")));
            nodeIds.add(nodeJobClient.startOn(job, spec, candidates.get(rank).nodeId()));
        }
        job.setEngineJobId(String.join(",", nodeIds));
        job.setRuntimeImage(String.join(",", images.stream().distinct().toList()));
        log.info("[TRAIN DISPATCH] multi-node jobId={} nodes={} master={}", job.getId(), nodeIds, masterAddr);
    }

    /**
     * 产物输出前缀：s3://{bucket}/{prefix}/tenant-{tenantId}/{outputName}[/{outputPath}]/。
     *
     * <p>输出名缺省回退语义化任务名；输出名已在上游做重名去重（-v2…）。</p>
     */
    private String buildOutputUri(com.maas.training.domain.entity.TrainingJob job) {
        return outputPrefixResolver.outputUri(job, TenantContext.getTenantId());
    }

    /** 语义化 slug：任务名（空格转 `-`，保留中文），空则 `job-<id>`。 */
    private static String slug(String name, Long id) {
        if (name == null || name.isBlank()) {
            return "job-" + id;
        }
        return name.trim().replaceAll("\\s+", "-");
    }
}
