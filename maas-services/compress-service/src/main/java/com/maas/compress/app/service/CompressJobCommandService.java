/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.compress.app.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.maas.common.core.error.ErrorCode;
import com.maas.common.core.exception.BizException;
import com.maas.compress.app.dto.CompressJobCreateCmd;
import com.maas.compress.domain.entity.CompressionJob;
import com.maas.compress.domain.port.CatalogClient;
import com.maas.compress.domain.repository.CompressionJobRepository;
import com.maas.compress.domain.vo.CompressMethod;
import com.maas.compress.domain.vo.CompressStatus;
import com.maas.compress.domain.vo.TargetQuant;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Map;

/**
 * 压缩任务写服务（app 层）。
 *
 * <p>分层：app。创建时跨服务校验源制品/基模/校准集引用；状态规则内聚在 {@link CompressionJob}。</p>
 */
@Service
public class CompressJobCommandService {

    private static final Logger log = LoggerFactory.getLogger(CompressJobCommandService.class);

    private final CompressionJobRepository jobRepository;
    private final CatalogClient catalogClient;
    private final CompressJobDispatchService dispatchService;
    private final CompressionPlanService planService;
    private final ObjectMapper objectMapper;

    public CompressJobCommandService(CompressionJobRepository jobRepository,
                                     CatalogClient catalogClient,
                                     CompressJobDispatchService dispatchService,
                                     CompressionPlanService planService,
                                     ObjectMapper objectMapper) {
        this.jobRepository = jobRepository;
        this.catalogClient = catalogClient;
        this.dispatchService = dispatchService;
        this.planService = planService;
        this.objectMapper = objectMapper;
    }

    /**
     * 创建压缩任务（status=pending），并校验引用可用。
     *
     * @param cmd 创建命令
     * @return 新建任务
     * @throws BizException 引用不存在 40400；不可用 41001
     */
    @Transactional
    public CompressionJob create(CompressJobCreateCmd cmd) {
        return createInternal(cmd, true, null, null, null);
    }

    /** 为线性 Plan 创建 TRANSFORM job（不重复包装单节点 plan）。 */
    @Transactional
    public CompressionJob createForPlan(CompressJobCreateCmd cmd, Long planId, Long planRunId,
                                        Long planStepRunId) {
        return createInternal(cmd, false, planId, planRunId, planStepRunId);
    }

    private CompressionJob createInternal(CompressJobCreateCmd cmd, boolean attachPlan,
                                          Long planId, Long planRunId, Long planStepRunId) {
        if (cmd.sourceModelId() == null && cmd.sourceArtifactId() == null) {
            throw new BizException(ErrorCode.INVALID_PARAM, "必须指定 sourceModelId 或 sourceArtifactId");
        }
        validateMethod(cmd);
        validateSource(cmd);
        validateCalibration(cmd.calibrationDatasetId());
        CompressionJob job = new CompressionJob();
        job.setName(cmd.name());
        job.setSourceModelId(cmd.sourceModelId());
        job.setSourceArtifactId(cmd.sourceArtifactId());
        job.setMethod(cmd.method());
        job.setTargetQuant(cmd.targetQuant());
        job.setCalibrationDatasetId(cmd.calibrationDatasetId());
        job.setConfigJson(writeJson(cmd.config()));
        job.setResourceSpecJson(writeJson(cmd.resourceSpec()));
        job.setStatus(CompressStatus.PENDING);
        job.setProgress(0);
        CompressionJob saved = jobRepository.save(job);
        if (attachPlan) {
            planService.attachSingleStep(saved);
        } else {
            saved.setPlanId(planId);
            saved.setPlanRunId(planRunId);
            saved.setPlanStepRunId(planStepRunId);
            jobRepository.update(saved);
        }
        log.debug("[SERVICE] createCompressJob jobId={} method={} targetQuant={} sourceModelId={} sourceArtifactId={}",
                saved.getId(), saved.getMethod(), saved.getTargetQuant(),
                saved.getSourceModelId(), saved.getSourceArtifactId());
        dispatchService.dispatchIfCompressorOnline(saved, cmd.failFast());
        return saved;
    }

    /**
     * 取消压缩任务。
     *
     * @param id 任务 ID
     * @return 更新后的任务
     * @throws BizException 不存在 40400；已结束 40000
     */
    @Transactional
    public CompressionJob cancel(Long id) {
        CompressionJob job = jobRepository.findById(id)
                .orElseThrow(() -> new BizException(ErrorCode.COMPRESS_JOB_NOT_FOUND, "压缩任务不存在"));
        if (job.isTerminal()) {
            throw new BizException(ErrorCode.TRAINING_JOB_TERMINAL, "任务已结束，无法取消");
        }
        job.cancel();
        jobRepository.update(job);
        try {
            dispatchService.cancelRuntime(job, "cancelled");
        } catch (Exception ex) {
            log.warn("[SERVICE] cancel runtime failed jobId={} error={}", id, ex.getMessage());
        }
        planService.syncFromJob(job);
        log.info("[SERVICE] cancelled compress job jobId={}", id);
        return job;
    }

    /** 方案执行前校验源可用性。 */
    public void assertSourceAvailable(Long sourceModelId, Long sourceArtifactId) {
        if (sourceArtifactId == null && sourceModelId == null) {
            throw new BizException(ErrorCode.INVALID_PARAM, "方案缺少源制品或基模");
        }
        if (sourceArtifactId != null) {
            CatalogClient.CatalogItem artifact = catalogClient.requireArtifact(sourceArtifactId);
            if ("deleted".equalsIgnoreCase(artifact.status())) {
                throw new BizException(ErrorCode.CATALOG_ITEM_UNAVAILABLE, "源制品已删除");
            }
            return;
        }
        CatalogClient.CatalogItem baseModel = catalogClient.requireBaseModel(sourceModelId);
        if ("deprecated".equalsIgnoreCase(baseModel.status())) {
            throw new BizException(ErrorCode.BASE_MODEL_DEPRECATED, "基模已废弃，不可用于压缩");
        }
    }

    /** 方案执行前校验兼容 worker。 */
    public void assertCompressorsOnline(java.util.Collection<String> methods) {
        dispatchService.assertCompressorsOnline(methods);
    }

    /** 校验方法/量化组合；GGUF 仅支持 Q4_K_M。 */
    private void validateMethod(CompressJobCreateCmd cmd) {
        if (cmd.method() == CompressMethod.GGUF) {
            if (cmd.targetQuant() != TargetQuant.Q4_K_M) {
                throw new BizException(ErrorCode.INVALID_PARAM, "GGUF 压缩仅支持 q4_k_m");
            }
            return;
        }
        if (cmd.targetQuant() == TargetQuant.Q4_K_M) {
            throw new BizException(ErrorCode.INVALID_PARAM, "q4_k_m 仅支持 gguf 方法");
        }
        if ((cmd.method() == CompressMethod.AWQ || cmd.method() == CompressMethod.GPTQ
                || cmd.method() == CompressMethod.PRUNE) && cmd.calibrationDatasetId() == null) {
            throw new BizException(ErrorCode.COMPRESS_CALIBRATION_REQUIRED, "AWQ/GPTQ/剪枝需要校准数据集");
        }
    }

    /** 校验源引用；不存在/不可用抛异常。 */
    private void validateSource(CompressJobCreateCmd cmd) {
        if (cmd.sourceArtifactId() != null) {
            CatalogClient.CatalogItem artifact = catalogClient.requireArtifact(cmd.sourceArtifactId());
            if ("deleted".equalsIgnoreCase(artifact.status())) {
                throw new BizException(ErrorCode.CATALOG_ITEM_UNAVAILABLE, "源制品已删除");
            }
            return;
        }
        CatalogClient.CatalogItem baseModel = catalogClient.requireBaseModel(cmd.sourceModelId());
        if ("deprecated".equalsIgnoreCase(baseModel.status())) {
            throw new BizException(ErrorCode.BASE_MODEL_DEPRECATED, "基模已废弃，不可用于压缩");
        }
    }

    /** 方案预检：校准集存在且可用；未指定跳过。 */
    public void assertCalibrationAvailable(Long datasetId) {
        validateCalibration(datasetId);
    }

    /** 校验校准集；未指定跳过。 */
    private void validateCalibration(Long datasetId) {
        if (datasetId == null) {
            return;
        }
        CatalogClient.CatalogItem dataset = catalogClient.requireDataset(datasetId);
        if (!"available".equalsIgnoreCase(dataset.status())) {
            throw new BizException(ErrorCode.CATALOG_ITEM_UNAVAILABLE,
                    "校准集不可用（status=" + dataset.status() + "）");
        }
        if ("block".equalsIgnoreCase(dataset.scanDisposition())
                || "quarantine".equalsIgnoreCase(dataset.scanDisposition())) {
            throw new BizException(ErrorCode.CATALOG_ITEM_UNAVAILABLE,
                    "校准集扫描处置为 " + dataset.scanDisposition() + "，禁止用于压缩");
        }
        if (dataset.purpose() != null && !"calibration".equalsIgnoreCase(dataset.purpose())) {
            throw new BizException(ErrorCode.CATALOG_ITEM_UNAVAILABLE,
                    "数据集用途为 " + dataset.purpose() + "，不能作为压缩校准集");
        }
    }

    /** JSON 序列化；为空返回 null。 */
    private String writeJson(Map<String, Object> map) {
        if (map == null || map.isEmpty()) {
            return null;
        }
        try {
            return objectMapper.writeValueAsString(map);
        } catch (JsonProcessingException ex) {
            throw new BizException(ErrorCode.INVALID_PARAM, "JSON 序列化失败");
        }
    }
}
