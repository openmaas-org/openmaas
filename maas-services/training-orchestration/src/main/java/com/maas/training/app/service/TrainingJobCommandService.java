/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.training.app.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.maas.common.core.error.ErrorCode;
import com.maas.common.core.exception.BizException;
import com.maas.training.app.dto.TrainingJobCreateCmd;
import com.maas.training.app.support.HeartbeatPolicy;
import com.maas.training.domain.entity.TrainingJob;
import com.maas.training.domain.port.CatalogClient;
import com.maas.training.domain.port.TrainingCommandPort;
import com.maas.training.domain.repository.TrainingJobRepository;
import com.maas.training.app.support.TrainingJobEventPublisher;
import com.maas.training.domain.vo.JobStatus;
import com.maas.training.domain.vo.TrainingMethod;
import com.maas.training.infrastructure.rpc.NodeJobClient;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.OffsetDateTime;
import java.util.Map;

/**
 * 训练任务写服务（app 层）。
 *
 * <p>分层：app。创建时跨服务校验基模/数据集引用；原子状态规则内聚在 {@link TrainingJob}。</p>
 */
@Service
public class TrainingJobCommandService {

    private static final Logger log = LoggerFactory.getLogger(TrainingJobCommandService.class);

    private final TrainingJobRepository jobRepository;
    private final CatalogClient catalogClient;
    private final TrainingJobDispatchService dispatchService;
    private final NodeJobClient nodeJobClient;
    private final ObjectMapper objectMapper;
    private final TrainingCheckpointService checkpointService;
    private final TrainingCommandPort commandPort;
    private final int defaultMaxRetries;
    private final HeartbeatPolicy heartbeatPolicy;
    private final TrainingJobEventPublisher eventPublisher;
    private final com.maas.training.app.support.TrainingWizardGuard wizardGuard;
    private final com.maas.training.domain.port.ArtifactRegistrar artifactRegistrar;
    private final com.maas.training.infrastructure.rpc.HttpDatasetTransformClient datasetTransformClient;
    private final String pauseMode;
    private final TrainerRecipeService trainerRecipeService;

    public TrainingJobCommandService(TrainingJobRepository jobRepository,
                                     CatalogClient catalogClient,
                                     TrainingJobDispatchService dispatchService,
                                     NodeJobClient nodeJobClient,
                                     ObjectMapper objectMapper,
                                     TrainingCheckpointService checkpointService,
                                     TrainingCommandPort commandPort,
                                     @org.springframework.beans.factory.annotation.Value("${maas.training.retry.max:10}") int defaultMaxRetries,
                                     HeartbeatPolicy heartbeatPolicy,
                                     TrainingJobEventPublisher eventPublisher,
                                     com.maas.training.app.support.TrainingWizardGuard wizardGuard,
                                     com.maas.training.domain.port.ArtifactRegistrar artifactRegistrar,
                                     com.maas.training.infrastructure.rpc.HttpDatasetTransformClient datasetTransformClient,
                                     @org.springframework.beans.factory.annotation.Value("${maas.training.pause-mode:checkpoint}") String pauseMode,
                                     TrainerRecipeService trainerRecipeService) {
        this.jobRepository = jobRepository;
        this.catalogClient = catalogClient;
        this.dispatchService = dispatchService;
        this.nodeJobClient = nodeJobClient;
        this.objectMapper = objectMapper;
        this.checkpointService = checkpointService;
        this.commandPort = commandPort;
        this.defaultMaxRetries = defaultMaxRetries;
        this.heartbeatPolicy = heartbeatPolicy;
        this.eventPublisher = eventPublisher;
        this.wizardGuard = wizardGuard;
        this.artifactRegistrar = artifactRegistrar;
        this.datasetTransformClient = datasetTransformClient;
        this.pauseMode = pauseMode == null || pauseMode.isBlank() ? "checkpoint" : pauseMode.trim();
        this.trainerRecipeService = trainerRecipeService;
    }

    /** 是否就地冻结暂停模式。 */
    private boolean freezeMode() {
        return "freeze".equalsIgnoreCase(pauseMode);
    }

    /**
     * 创建训练任务（status=pending），并校验引用的基模/数据集可用。
     *
     * @param cmd 创建命令
     * @return 新建任务
     * @throws BizException 引用不存在 40400；不可用 41001
     */
    /** 按名称查询最近任务（幂等辅助）；不存在返回空。 */
    public java.util.Optional<TrainingJob> findByName(String name) {
        return jobRepository.findByName(name);
    }

    @Transactional
    public TrainingJob create(TrainingJobCreateCmd cmd) {
        // 同名幂等：同参数直接复用；参数不同拒绝，避免静默覆盖。
        java.util.Optional<TrainingJob> existing = jobRepository.findByName(cmd.name());
        if (existing.isPresent()) {
            TrainingJob job = existing.get();
            boolean same = java.util.Objects.equals(job.getBaseModelId(), cmd.baseModelId())
                    && java.util.Objects.equals(job.getDatasetId(), cmd.datasetId())
                    && java.util.Objects.equals(job.getMethod(), cmd.method());
            if (!same) {
                throw new BizException(ErrorCode.INVALID_PARAM,
                        "同名训练任务参数不同，请更换任务名称: " + cmd.name());
            }
            return job;
        }
        CatalogClient.CatalogItem baseModel = catalogClient.requireBaseModel(cmd.baseModelId());
        if ("deprecated".equalsIgnoreCase(baseModel.status())) {
            throw new BizException(ErrorCode.BASE_MODEL_DEPRECATED, "基模已废弃，不可用于训练");
        }
        CatalogClient.CatalogItem dataset = catalogClient.requireDataset(cmd.datasetId());
        if (!"available".equalsIgnoreCase(dataset.status())) {
            throw new BizException(ErrorCode.CATALOG_ITEM_UNAVAILABLE,
                    "数据集不可用（status=" + dataset.status() + "）");
        }
        // 基模/数据集模态预检：尽早拒绝 modality=robot 等错误元数据。
        java.util.List<String> dsMods = dataset.modality() == null || dataset.modality().isBlank()
                ? null : java.util.List.of(dataset.modality());
        trainerRecipeService.assertJobCapability(
                cmd.method() == null ? "lora" : cmd.method().wire(),
                cmd.trainerId(), baseModel.modality(), dsMods);
        // 向导字段护栏（开关控制；42202/42203/42204/42201）
        wizardGuard.validateCreate(cmd);
        TrainingJob job = new TrainingJob();
        job.setName(cmd.name());
        job.setBaseModelId(cmd.baseModelId());
        job.setDatasetId(cmd.datasetId());
        job.setMethod(cmd.method());
        job.setConfigJson(writeJson(cmd.hyperparams()));
        job.setPriority(cmd.priority() == null ? 5 : cmd.priority());
        job.setResourcePool(cmd.resourcePool());
        job.setGpuType(cmd.gpuType());
        job.setTargetNodeId(cmd.nodeId());
        job.setImageOverride(cmd.imageOverride());
        job.setGpuCount(cmd.gpuCount());
        job.setBackend(blankToNull(cmd.backend()));
        job.setNodeCount(cmd.nodeCount());
        job.setTrainerId(cmd.trainerId());
        job.setRetryCount(0);
        job.setMaxRetries(cmd.maxRetries() == null ? defaultMaxRetries : cmd.maxRetries());
        job.setAutoRetry(cmd.autoRetry() == null || cmd.autoRetry());
        job.setHeartbeatSeconds(cmd.heartbeatSeconds());
        job.setDescription(cmd.description());
        job.setTagsJson(writeTags(cmd.tags()));
        job.setBaseModelVariant(blankToNull(cmd.baseModelVariant()));
        job.setValidationDatasetId(cmd.validationDatasetId());
        job.setTestDatasetId(cmd.testDatasetId());
        job.setTrainSubsetId(cmd.trainSubsetId());
        job.setValidationSubsetId(cmd.validationSubsetId());
        job.setTestSubsetId(cmd.testSubsetId());
        job.setTrainSplit(blankToNull(cmd.trainSplit()));
        job.setValidationSplit(blankToNull(cmd.validationSplit()));
        job.setTestSplit(blankToNull(cmd.testSplit()));
        job.setOutputName(resolveOutputName(cmd, baseModel.name()));
        job.setOutputPath(blankToNull(cmd.outputPath()));
        if (cmd.resumeFrom() != null && !cmd.resumeFrom().isBlank()) {
            job.setCheckpointPath(cmd.resumeFrom().trim());
        }
        job.setStatus(JobStatus.PENDING);
        job.setProgress(0);
        job.setSubmittedAt(OffsetDateTime.now());
        TrainingJob saved = jobRepository.save(job);
        // F2：派发（含远程调用）移至事务提交后，避免长事务/回滚不一致
        dispatchAfterCommit(saved);
        materializeAfterCommit(saved);
        return saved;
    }

    /**
     * 取消训练任务。
     *
     * @param id 任务 ID
     * @return 更新后的任务
     * @throws BizException 不存在 40400；已结束 40000
     */
    @Transactional
    public TrainingJob cancel(Long id) {
        TrainingJob job = requireJob(id);
        if (job.isTerminal()) {
            throw new BizException(ErrorCode.TRAINING_JOB_TERMINAL, "任务已结束，无法取消");
        }
        job.cancel();
        jobRepository.update(job);
        if (nodeJobClient.containerized()) {
            nodeJobClient.cancel(id, job.getEngineJobId());
        }
        eventPublisher.publish(job);
        return job;
    }

    /**
     * 暂停训练任务（running/queued/pending）：请求运行时优雅停止并释放显存，任务置 paused。
     *
     * <p>幂等：已 paused 直接返回；终态抛 40000。续跑请从检查点新建任务（携带 resumeFrom）。</p>
     *
     * @param id 任务 ID
     * @return 更新后的任务
     * @throws BizException 不存在 40400；已结束 40000
     */
    @Transactional
    /** 暂停策略：显式 mode 优先；否则按资源类型——GPU 任务释放资源，CPU 任务冻结（短停）。 */
    private boolean decideFreeze(TrainingJob job) {
        String mode = job.getPauseMode();
        if (mode != null && !mode.isBlank()) {
            return "freeze".equalsIgnoreCase(mode.trim());
        }
        Integer gpu = job.getGpuCount();
        return gpu == null || gpu <= 0;
    }

    /**
     * 暂停（显式模式）：freeze=保留资源（短停）；checkpoint=保存并释放（长停）。
     *
     * @param id   任务 ID
     * @param mode 模式（空=按资源类型自动）
     * @return 任务
     */
    @Transactional
    public TrainingJob pause(Long id, String mode) {
        if (mode != null && !mode.isBlank()) {
            TrainingJob j = requireJob(id);
            j.setPauseMode(mode.trim().toLowerCase());
            jobRepository.update(j);
        }
        return pause(id);
    }

    public TrainingJob pause(Long id) {
        TrainingJob job = requireJob(id);
        if (job.getStatus() == JobStatus.PAUSED) {
            eventPublisher.publish(job);
            return job;
        }
        if (job.isTerminal()) {
            throw new BizException(ErrorCode.TRAINING_JOB_TERMINAL, "任务已结束，无法暂停");
        }
        boolean freeze = decideFreeze(job);
        job.setPauseMode(freeze ? "freeze" : "checkpoint");
        if (job.getStatus() == JobStatus.RUNNING) {
            if (nodeJobClient.containerized()) {
                if (freeze) {
                    nodeJobClient.control(id, job.getEngineJobId(), "freeze", Boolean.TRUE, null);  // 就地冻结，容器保持
                } else {
                    nodeJobClient.cancel(id, job.getEngineJobId());   // 保存并退出，释放资源
                }
            } else {
                commandPort.pauseTask(String.valueOf(id), job.getEngineJobId());
            }
        }
        job.markPaused();
        jobRepository.update(job);
        eventPublisher.publish(job);
        return job;
    }

    /**
     * 手动重试（仅 failed）：FAILED→QUEUED，计数 +1 并重新派发。
     *
     * @param id 任务 ID
     * @return 更新后的任务
     * @throws BizException 不存在 40400；非 failed 40000
     */
    @Transactional
    public TrainingJob retry(Long id) {
        TrainingJob job = requireJob(id);
        if (job.getStatus() != JobStatus.FAILED) {
            throw new BizException(ErrorCode.TRAINING_JOB_STATE, "仅失败的任务可重试，当前: " + job.getStatus());
        }
        if (job.getCheckpointPath() == null || job.getCheckpointPath().isBlank()) {
            job.setCheckpointPath("latest");   // 有检查点则续跑（配方 checkpoint.resume 决定是否生效）
        }
        job.beginRetry();
        jobRepository.update(job);
        dispatchAfterCommit(job);
        eventPublisher.publish(job);
        return job;
    }

    /**
     * 续跑（仅 paused）：PAUSED→QUEUED，从最近检查点继续。
     *
     * @param id 任务 ID
     * @return 更新后的任务
     * @throws BizException 不存在 40400；非 paused 40000
     */
    @Transactional
    public TrainingJob resume(Long id) {
        TrainingJob job = requireJob(id);
        if (job.getStatus() != JobStatus.PAUSED) {
            throw new BizException(ErrorCode.TRAINING_JOB_STATE, "仅已暂停的任务可续跑，当前: " + job.getStatus());
        }
        // 就地冻结模式（按任务记录）：解除冻结、原容器继续（不重派）
        if ("freeze".equalsIgnoreCase(job.getPauseMode()) && nodeJobClient.containerized()
                && job.getEngineJobId() != null && !job.getEngineJobId().isBlank()) {
            nodeJobClient.control(id, job.getEngineJobId(), "freeze", Boolean.FALSE, null);
            job.markRunning();
            job.setPauseMode(null);
            jobRepository.update(job);
            eventPublisher.publish(job);
            return job;
        }
        job.setCheckpointPath("latest");
        job.setPauseMode("checkpoint");
        job.resume();
        jobRepository.update(job);
        dispatchAfterCommit(job);
        eventPublisher.publish(job);
        return job;
    }

    /**
     * 动态调整学习率（仅运行中容器化任务；安全子集：learning_rate）。
     *
     * @param id           任务 ID
     * @param learningRate 新学习率
     * @return 任务
     * @throws BizException 非容器化/非运行中 40000；学习率非法 40000
     */
    /**
     * 从检查点续训：复制原任务参数新建任务，resumeFrom=检查点（共享内核：复用 create 校验/下发）。
     *
     * @param id   原任务 ID
     * @param step 检查点 step（null=最新）
     * @return 新建任务
     */
    @Transactional
    public TrainingJob resumeFromCheckpoint(Long id, Integer step) {
        TrainingJob src = requireJob(id);
        var list = checkpointService.list(id);
        var cp = step == null ? list.stream().findFirst().orElse(null)
                : list.stream().filter(c -> c.step() == step).findFirst().orElse(null);
        if (cp == null) {
            throw new BizException(ErrorCode.INVALID_PARAM,
                    step == null ? "该任务暂无可用检查点" : "检查点不存在: step=" + step);
        }
        java.util.Map<String, Object> hyper = null;
        java.util.List<String> tags = null;
        try {
            if (src.getConfigJson() != null && !src.getConfigJson().isBlank()) {
                hyper = objectMapper.readValue(src.getConfigJson(),
                        new com.fasterxml.jackson.core.type.TypeReference<>() { });
            }
            if (src.getTagsJson() != null && !src.getTagsJson().isBlank()) {
                tags = objectMapper.readValue(src.getTagsJson(),
                        new com.fasterxml.jackson.core.type.TypeReference<>() { });
            }
        } catch (Exception ignored) {
            // 配置解析失败时以空值继续（create 会做基础校验）
        }
        String base = (src.getName() == null || src.getName().isBlank()) ? "job-" + id : src.getName();
        String suffix = "-r" + cp.step();
        TrainingJobCreateCmd cmd = new TrainingJobCreateCmd(
                base + suffix, src.getBaseModelId(), src.getDatasetId(), src.getMethod(), hyper,
                src.getPriority(), src.getTargetNodeId(), src.getImageOverride(), src.getResourcePool(),
                src.getGpuType(), src.getGpuCount(), src.getBackend(), src.getNodeCount(), src.getTrainerId(),
                src.getMaxRetries(), src.getAutoRetry(), src.getHeartbeatSeconds(), cp.path(),
                src.getDescription(), tags, src.getBaseModelVariant(), src.getValidationDatasetId(),
                src.getTestDatasetId(), src.getTrainSubsetId(), src.getValidationSubsetId(),
                src.getTestSubsetId(),
                (src.getOutputName() == null || src.getOutputName().isBlank() ? base : src.getOutputName()) + suffix,
                src.getOutputPath(), src.getTrainSplit(),
                src.getValidationSplit(), src.getTestSplit());
        TrainingJob job = create(cmd);
        log.info("[TRAIN RESUME-FROM] src={} step={} new={} resumeFrom={}", id, cp.step(), job.getId(), cp.path());
        return job;
    }

    public TrainingJob updateHyperparams(Long id, Double learningRate) {
        TrainingJob job = requireJob(id);
        if (learningRate == null || !Double.isFinite(learningRate) || learningRate < 0) {
            throw new BizException(ErrorCode.INVALID_PARAM, "学习率非法: " + learningRate);
        }
        if (!nodeJobClient.containerized() || job.getStatus() != JobStatus.RUNNING) {
            throw new BizException(ErrorCode.TRAINING_JOB_STATE, "仅运行中的容器化任务支持动态超参");
        }
        nodeJobClient.control(id, job.getEngineJobId(), "hp", null, learningRate);
        eventPublisher.publish(job);
        return job;
    }

    /**
     * 放弃（仅 failed）：FAILED→ABANDONED（终态）。
     *
     * @param id 任务 ID
     * @return 更新后的任务
     * @throws BizException 不存在 40400；非 failed 40000
     */
    @Transactional
    public TrainingJob abandon(Long id) {
        TrainingJob job = requireJob(id);
        if (job.getStatus() != JobStatus.FAILED) {
            throw new BizException(ErrorCode.TRAINING_JOB_STATE, "仅失败的任务可放弃，当前: " + job.getStatus());
        }
        job.markAbandoned("abandoned by operator");
        jobRepository.update(job);
        eventPublisher.publish(job);
        return job;
    }

    /**
     * 人工复活（仅 abandoned）：ABANDONED→QUEUED，重置重试计数并重新派发。
     *
     * @param id 任务 ID
     * @return 更新后的任务
     * @throws BizException 不存在 40400；非 abandoned 40000
     */
    @Transactional
    public TrainingJob revive(Long id) {
        TrainingJob job = requireJob(id);
        if (job.getStatus() != JobStatus.ABANDONED) {
            throw new BizException(ErrorCode.TRAINING_JOB_STATE, "仅已放弃的任务可复活，当前: " + job.getStatus());
        }
        job.revive();
        jobRepository.update(job);
        dispatchAfterCommit(job);
        eventPublisher.publish(job);
        return job;
    }

    /**
     * 请求手动保存检查点。
     *
     * @param id 任务 ID
     * @return 更新后的任务
     * @throws BizException 任务不存在 40400；非运行中 40000
     */
    @Transactional
    public TrainingJob saveCheckpoint(Long id) {
        TrainingJob job = requireJob(id);
        if (job.getStatus() != com.maas.training.domain.vo.JobStatus.RUNNING) {
            throw new BizException(ErrorCode.TRAINING_JOB_STATE, "仅运行中的任务可手动保存检查点");
        }
        if (nodeJobClient.containerized() && job.getEngineJobId() != null && !job.getEngineJobId().isBlank()) {
            // 容器化任务无 WS 会话：经节点写 /tmp/maas-train/save_checkpoint 标记，运行时按步消费
            nodeJobClient.control(id, job.getEngineJobId(), "save_checkpoint", null, null);
        } else {
            commandPort.requestSaveCheckpoint(String.valueOf(id), job.getEngineJobId());
        }
        eventPublisher.publish(job);
        return job;
    }

    /**
     * 节点离线：将该节点在途 RUNNING 任务置 failed（P4）。
     *
     * @param nodeId 节点 ID
     * @return 受影响任务数
     */
    @Transactional
    public int onNodeOffline(String nodeId) {
        if (nodeId == null || nodeId.isBlank()) {
            return 0;
        }
        int affected = 0;
        for (TrainingJob job : jobRepository.findByStatus(JobStatus.RUNNING)) {
            if (job.getEngineJobId() != null && java.util.Arrays.asList(job.getEngineJobId().split(",")).contains(nodeId)) {
                job.markFailed("node_offline: 节点 " + nodeId + " 失联");
                jobRepository.update(job);
                affected++;
            }
        }
        if (affected > 0) {
            log.info("[JOB NODE OFFLINE] node={} marked {} running job(s) failed", nodeId, affected);
        }
        return affected;
    }

    /**
     * 编辑训练任务（状态×字段矩阵，ADR-0009/编辑规划）。
     *
     * <p>轻量（名称/描述/标签/优先级）任意非终态；调度（资源/配方/超参/重试/续跑）仅未启动/暂停/失败；
     * 模型/数据集/变体与输出仅未派发（PENDING/QUEUED）。越权字段 → 42207。</p>
     *
     * @param id  任务 ID
     * @param req 编辑请求
     * @return 更新后的任务
     * @throws BizException 不存在 40400；终态 40000；状态不允许该字段 42207
     */
    @Transactional
    public TrainingJob update(Long id, com.maas.training.adapter.web.dto.TrainingJobUpdateRequest req) {
        TrainingJob job = requireJob(id);
        if (job.isTerminal()) {
            throw new BizException(ErrorCode.TRAINING_JOB_TERMINAL, "任务已结束，无法编辑");
        }
        gateEditGroups(req, job.getStatus());
        applyLightweight(job, req);
        applyDataModel(job, req);
        applyOutput(job, req);
        applyScheduling(job, req);
        wizardGuard.validateUpdate(req, job);
        jobRepository.update(job);
        eventPublisher.publish(job);
        return job;
    }

    /** 状态×字段矩阵门控：越权字段抛 42207。 */
    private void gateEditGroups(com.maas.training.adapter.web.dto.TrainingJobUpdateRequest req, JobStatus st) {
        boolean dataModel = req.baseModelId() != null || req.datasetId() != null
                || req.baseModelVariant() != null || req.validationDatasetId() != null
                || req.testDatasetId() != null || req.trainSubsetId() != null
                || req.validationSubsetId() != null || req.testSubsetId() != null
                || req.trainSplit() != null
                || req.validationSplit() != null || req.testSplit() != null;
        if (dataModel && !isPreStart(st)) {
            throw new BizException(ErrorCode.TRAINING_FIELD_NOT_EDITABLE,
                    "已开始的任务不可更换基模/数据集/变体，当前: " + st);
        }
        boolean output = req.outputName() != null || req.outputPath() != null;
        if (output && !isPreStart(st)) {
            throw new BizException(ErrorCode.TRAINING_FIELD_NOT_EDITABLE,
                    "已开始的任务不可修改输出名/路径，当前: " + st);
        }
        boolean scheduling = req.gpuCount() != null || req.nodeCount() != null
                || req.resourcePool() != null || req.gpuType() != null
                || req.trainerId() != null || req.method() != null || req.hyperparams() != null
                || req.autoRetry() != null || req.maxRetries() != null
                || req.heartbeatSeconds() != null || req.resumeFrom() != null;
        if (scheduling && !isSchedulingEditable(st)) {
            throw new BizException(ErrorCode.TRAINING_FIELD_NOT_EDITABLE,
                    "运行中的任务仅可编辑名称/描述/标签/优先级，当前: " + st);
        }
    }

    /** 未派发（可更换模型/数据集/输出）。 */
    private static boolean isPreStart(JobStatus st) {
        return st == JobStatus.PENDING || st == JobStatus.QUEUED;
    }

    /** 调度字段可编辑状态（未启动/暂停/失败）。 */
    private static boolean isSchedulingEditable(JobStatus st) {
        return isPreStart(st) || st == JobStatus.PAUSED || st == JobStatus.FAILED;
    }

    /** 轻量字段：名称/优先级/描述/标签。 */
    private void applyLightweight(TrainingJob job, com.maas.training.adapter.web.dto.TrainingJobUpdateRequest req) {
        if (req.name() != null) {
            if (req.name().isBlank()) {
                throw new BizException(ErrorCode.TRAINING_NAME_REQUIRED, "任务名不能为空");
            }
            job.setName(req.name().trim());
        }
        if (req.priority() != null) {
            job.setPriority(req.priority());
        }
        if (req.description() != null) {
            job.setDescription(blankToNull(req.description()));
        }
        if (req.tags() != null) {
            job.setTagsJson(writeTags(req.tags()));
        }
    }

    /** 模型/数据集/变体（仅未派发，门控已在上游）。 */
    private void applyDataModel(TrainingJob job, com.maas.training.adapter.web.dto.TrainingJobUpdateRequest req) {
        if (req.baseModelId() != null) {
            job.setBaseModelId(req.baseModelId());
        }
        if (req.datasetId() != null) {
            job.setDatasetId(req.datasetId());
        }
        if (req.baseModelVariant() != null) {
            job.setBaseModelVariant(blankToNull(req.baseModelVariant()));
        }
        if (req.validationDatasetId() != null) {
            job.setValidationDatasetId(req.validationDatasetId());
        }
        if (req.testDatasetId() != null) {
            job.setTestDatasetId(req.testDatasetId());
        }
        if (req.trainSubsetId() != null) {
            job.setTrainSubsetId(req.trainSubsetId());
        }
        if (req.validationSubsetId() != null) {
            job.setValidationSubsetId(req.validationSubsetId());
        }
        if (req.testSubsetId() != null) {
            job.setTestSubsetId(req.testSubsetId());
        }
        if (req.trainSplit() != null) {
            job.setTrainSplit(blankToNull(req.trainSplit()));
        }
        if (req.validationSplit() != null) {
            job.setValidationSplit(blankToNull(req.validationSplit()));
        }
        if (req.testSplit() != null) {
            job.setTestSplit(blankToNull(req.testSplit()));
        }
    }

    /** 输出名/路径（仅未派发，门控已在上游）。 */
    private void applyOutput(TrainingJob job, com.maas.training.adapter.web.dto.TrainingJobUpdateRequest req) {
        if (req.outputName() != null) {
            job.setOutputName(blankToNull(req.outputName()));
        }
        if (req.outputPath() != null) {
            job.setOutputPath(blankToNull(req.outputPath()));
        }
    }

    /** 调度字段：资源/配方/超参/重试/心跳/续跑。 */
    private void applyScheduling(TrainingJob job, com.maas.training.adapter.web.dto.TrainingJobUpdateRequest req) {
        if (req.gpuCount() != null) {
            job.setGpuCount(req.gpuCount());
        }
        if (req.nodeCount() != null) {
            job.setNodeCount(req.nodeCount());
        }
        if (req.resourcePool() != null) {
            job.setResourcePool(req.resourcePool());
        }
        if (req.gpuType() != null) {
            job.setGpuType(req.gpuType());
        }
        if (req.trainerId() != null) {
            job.setTrainerId(req.trainerId());
        }
        if (req.method() != null) {
            job.setMethod(TrainingMethod.fromWire(req.method()));
        }
        if (req.hyperparams() != null) {
            job.setConfigJson(writeJson(req.hyperparams()));
        }
        if (req.autoRetry() != null) {
            job.setAutoRetry(req.autoRetry());
        }
        if (req.maxRetries() != null) {
            job.setMaxRetries(req.maxRetries());
        }
        if (req.heartbeatSeconds() != null) {
            job.setHeartbeatSeconds(req.heartbeatSeconds() <= 0 ? null
                    : (int) heartbeatPolicy.timeoutSeconds(req.heartbeatSeconds(), null));
        }
        if (req.resumeFrom() != null) {
            job.setCheckpointPath(req.resumeFrom().isBlank() ? null : req.resumeFrom().trim());
        }
    }

    /**
     * 运行期更新设置（autoRetry / heartbeatSeconds），仅非终态。
     *
     * @param id                任务 ID
     * @param autoRetry         是否自动重试（可空=不变）
     * @param heartbeatSeconds  静默超时覆盖（可空=不变；0=清除覆盖）
     * @return 更新后的任务
     * @throws BizException 不存在 40400；终态 40000
     */
    @Transactional
    public TrainingJob updateSettings(Long id, Boolean autoRetry, Integer heartbeatSeconds) {
        TrainingJob job = requireJob(id);
        if (job.isTerminal()) {
            throw new BizException(ErrorCode.TRAINING_JOB_TERMINAL, "任务已结束，无法修改设置");
        }
        if (autoRetry != null) {
            job.setAutoRetry(autoRetry);
        }
        if (heartbeatSeconds != null) {
            job.setHeartbeatSeconds(heartbeatSeconds <= 0 ? null
                    : (int) heartbeatPolicy.timeoutSeconds(heartbeatSeconds, null));
        }
        jobRepository.update(job);
        eventPublisher.publish(job);
        return job;
    }

    /** 事务提交后派发；无事务时直接派发。 */
    private void dispatchAfterCommit(TrainingJob job) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    dispatchService.dispatchIfTrainerOnline(job);
                }
            });
        } else {
            dispatchService.dispatchIfTrainerOnline(job);
        }
    }

    /** 采样物化（C1 不等待）：事务提交后异步触发 dataset-service 派生；best-effort。 */
    private void materializeAfterCommit(TrainingJob job) {
        Runnable run = () -> triggerMaterialize(job);
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    run.run();
                }
            });
        } else {
            run.run();
        }
    }

    private void triggerMaterialize(TrainingJob job) {
        if (job.getConfigJson() == null) {
            return;
        }
        try {
            com.fasterxml.jackson.databind.JsonNode sampling = objectMapper.readTree(job.getConfigJson()).path("sampling");
            triggerSplit(sampling, "train", job.getDatasetId());
            triggerSplit(sampling, "validation", job.getValidationDatasetId());
            triggerSplit(sampling, "test", job.getTestDatasetId());
        } catch (Exception ex) {  // noqa: BLE001
            log.warn("[TRAIN MATERIALIZE] parse sampling failed job={}: {}", job.getId(), ex.getMessage());
        }
    }

    private void triggerSplit(com.fasterxml.jackson.databind.JsonNode sampling, String split, Long datasetId) {
        if (datasetId == null) {
            return;
        }
        com.fasterxml.jackson.databind.JsonNode n = sampling.path(split);
        if (!n.path("materialize").asBoolean(false)) {
            return;
        }
        datasetTransformClient.triggerSample(datasetId, split, n.path("mode").asText("ratio"),
                n.path("ratio").asDouble(0.1), n.path("count").asLong(0), n.path("seed").asInt(42));
    }

    /** 加载任务，不存在抛 40400。 */
    private TrainingJob requireJob(Long id) {
        return jobRepository.findById(id)
                .orElseThrow(() -> new BizException(ErrorCode.TRAINING_JOB_NOT_FOUND, "训练任务不存在"));
    }

    /** 超参序列化；为空返回 null。 */
    private String writeJson(Map<String, Object> hyperparams) {
        if (hyperparams == null || hyperparams.isEmpty()) {
            return null;
        }
        try {
            return objectMapper.writeValueAsString(hyperparams);
        } catch (JsonProcessingException ex) {
            throw new BizException(ErrorCode.INVALID_PARAM, "超参序列化失败");
        }
    }

    /** 标签列表 → JSON 文本；空返回 null。 */
    private String writeTags(java.util.List<String> tags) {
        if (tags == null || tags.isEmpty()) {
            return null;
        }
        try {
            return objectMapper.writeValueAsString(tags);
        } catch (JsonProcessingException ex) {
            throw new BizException(ErrorCode.INVALID_PARAM, "标签序列化失败");
        }
    }

    /** 空白 → null，否则去空白。 */
    private static String blankToNull(String s) {
        return (s == null || s.isBlank()) ? null : s.trim();
    }

    /** 输出名：显式优先；仅在向导开关开启且未显式时给服务端默认（保证旧请求零变化）。 */
    private String resolveOutputName(TrainingJobCreateCmd cmd, String baseModelName) {
        String explicit = blankToNull(cmd.outputName());
        String base = explicit != null ? explicit
                : (wizardGuard.enabled() ? wizardGuard.defaultOutputName(baseModelName, cmd.baseModelId()) : null);
        // 显式或默认名均做去重（重名自动追加 -v2/-v3…，不覆盖历史）
        return uniqueArtifactName(base);
    }

    /** 制品重名时追加版本后缀 -v2/-v3…（不覆盖历史）。 */
    private String uniqueArtifactName(String base) {
        if (base == null || base.isBlank()) {
            return base;
        }
        String name = base;
        int v = 2;
        while (v < 100 && artifactRegistrar.existsByName(name)) {
            name = base + "-v" + v;
            v++;
        }
        return name;
    }
}
