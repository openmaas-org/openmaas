/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.training.app.support;

import com.maas.common.core.error.ErrorCode;
import com.maas.common.core.exception.BizException;
import com.maas.training.app.dto.TrainingJobCreateCmd;
import com.maas.training.domain.entity.TrainingJob;
import com.maas.training.domain.port.CatalogClient;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;

/**
 * 训练向导字段护栏（ADR-0014 / P1）：变体可调度、验证/测试集就绪、输出名/路径校验与服务端默认。
 *
 * <p>分层：app/support。受开关 {@code maas.training.wizard.enabled} 控制：关闭时跳过新校验（宽松，
 * 仅保留既有基模/数据集校验），新字段仍被接受与存储。</p>
 */
@Component
public class TrainingWizardGuard {

    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("yyyyMMdd");

    private final CatalogClient catalogClient;
    private final RecipeHyperparamValidator hyperparamValidator;
    private final boolean enabled;
    private final boolean leakageBlock;

    /** 测试/旧调用兼容构造（默认不阻断泄漏）。 */
    public TrainingWizardGuard(CatalogClient catalogClient,
                               RecipeHyperparamValidator hyperparamValidator,
                               boolean enabled) {
        this(catalogClient, hyperparamValidator, enabled, false);
    }

    @org.springframework.beans.factory.annotation.Autowired
    public TrainingWizardGuard(CatalogClient catalogClient,
                               RecipeHyperparamValidator hyperparamValidator,
                               @Value("${maas.training.wizard.enabled:false}") boolean enabled,
                               @Value("${maas.training.leakage.block:false}") boolean leakageBlock) {
        this.catalogClient = catalogClient;
        this.hyperparamValidator = hyperparamValidator;
        this.enabled = enabled;
        this.leakageBlock = leakageBlock;
    }

    /** 是否启用向导严格校验（开关）。 */
    public boolean enabled() {
        return enabled;
    }

    /**
     * 创建前校验。
     *
     * @param cmd 创建命令
     * @throws BizException 42202/42203/42204/42201
     */
    public void validateCreate(TrainingJobCreateCmd cmd) {
        if (leakageBlock && notBlank(cmd.trainSplit())) {
            requireNoLeakage(cmd.datasetId());
        }
        if (!enabled) {
            return;
        }
        if (cmd.validationDatasetId() != null) {
            requireReadyDataset(cmd.validationDatasetId(), "验证集");
        }
        if (cmd.testDatasetId() != null) {
            requireReadyDataset(cmd.testDatasetId(), "测试集");
        }
        if (notBlank(cmd.baseModelVariant())) {
            requireSchedulableVariant(cmd.baseModelId(), cmd.baseModelVariant());
        }
        if (notBlank(cmd.trainSplit()) && (cmd.trainSubsetId() != null
                || cmd.validationSubsetId() != null || cmd.testSubsetId() != null
                || cmd.validationDatasetId() != null || cmd.testDatasetId() != null)) {
            throw new BizException(ErrorCode.INVALID_PARAM,
                    "训练版本 split 不能与 subset/独立验证测试集同时使用");
        }
        requireSubset(cmd.datasetId(), cmd.trainSubsetId(), "训练集子集");
        requireSubset(cmd.validationDatasetId(), cmd.validationSubsetId(), "验证集子集");
        requireSubset(cmd.testDatasetId(), cmd.testSubsetId(), "测试集子集");
        validateOutputName(cmd.outputName());
        validateOutputPath(cmd.outputPath());
        hyperparamValidator.validate(cmd.trainerId(),
                cmd.method() == null ? null : cmd.method().wire(), cmd.hyperparams());
    }

    /**
     * 更新前校验（仅校验提供了的新字段）。
     *
     * @param req 更新请求
     * @param job 当前任务
     * @throws BizException 42202/42203/42204/42201
     */
    public void validateUpdate(com.maas.training.adapter.web.dto.TrainingJobUpdateRequest req, TrainingJob job) {
        Long versionId = req.datasetId() != null ? req.datasetId() : job.getDatasetId();
        String split = req.trainSplit() != null ? req.trainSplit() : job.getTrainSplit();
        if (leakageBlock && notBlank(split)) {
            requireNoLeakage(versionId);
        }
        if (!enabled) {
            return;
        }
        if (req.validationDatasetId() != null) {
            requireReadyDataset(req.validationDatasetId(), "验证集");
        }
        if (req.testDatasetId() != null) {
            requireReadyDataset(req.testDatasetId(), "测试集");
        }
        if (notBlank(req.baseModelVariant())) {
            requireSchedulableVariant(job.getBaseModelId(), req.baseModelVariant());
        }
        Long trainDs = req.datasetId() != null ? req.datasetId() : job.getDatasetId();
        Long valDs = req.validationDatasetId() != null ? req.validationDatasetId() : job.getValidationDatasetId();
        Long testDs = req.testDatasetId() != null ? req.testDatasetId() : job.getTestDatasetId();
        Long trainSub = req.trainSubsetId() != null ? req.trainSubsetId() : job.getTrainSubsetId();
        Long valSub = req.validationSubsetId() != null ? req.validationSubsetId() : job.getValidationSubsetId();
        Long testSub = req.testSubsetId() != null ? req.testSubsetId() : job.getTestSubsetId();
        if (req.trainSubsetId() != null || req.validationSubsetId() != null || req.testSubsetId() != null) {
            requireSubset(trainDs, trainSub, "训练集子集");
            requireSubset(valDs, valSub, "验证集子集");
            requireSubset(testDs, testSub, "测试集子集");
        }
        if (req.outputName() != null) {
            validateOutputName(req.outputName());
        }
        if (req.outputPath() != null) {
            validateOutputPath(req.outputPath());
        }
        if (req.hyperparams() != null) {
            String trainerId = req.trainerId() != null ? req.trainerId() : job.getTrainerId();
            String method = req.method() != null ? req.method()
                    : (job.getMethod() == null ? null : job.getMethod().wire());
            hyperparamValidator.validate(trainerId, method, req.hyperparams());
        }
    }

    /** 输出产物名默认：{base 末段 slug}-finetune-{yyyyMMdd}。 */
    public String defaultOutputName(String baseModelName, Long baseModelId) {
        String base = baseModelName == null ? "" : baseModelName;
        int slash = base.lastIndexOf('/');
        if (slash >= 0) {
            base = base.substring(slash + 1);
        }
        base = base.replaceAll("[^A-Za-z0-9._-]", "-");
        if (base.isBlank()) {
            base = String.valueOf(baseModelId);
        }
        return base + "-finetune-" + LocalDate.now().format(DATE);
    }

    /** 变体须存在且可调度（不存在/不可调度 → 42202）。 */
    private void requireSchedulableVariant(Long baseModelId, String variant) {
        CatalogClient.CatalogItem v = catalogClient.requireVariant(baseModelId, variant.trim());
        if (v == null) {
            throw new BizException(ErrorCode.TRAINING_VARIANT_UNSCHEDULABLE, "变体不存在: " + variant);
        }
    }

    /** 子集须存在且属于对应数据集（不存在/不归属 → 42203）。 */
    /** 泄漏阻断：训练版本存在跨 split 文件/行重复时拒绝。 */
    private void requireNoLeakage(Long datasetId) {
        CatalogClient.TrainingLeakage leakage = catalogClient.requireTrainingLeakage(datasetId);
        if (leakage.fileDuplicates() > 0 || leakage.rowDuplicates() > 0) {
            throw new BizException(ErrorCode.INVALID_PARAM,
                    "训练版本存在跨 split 泄漏: files=" + leakage.fileDuplicates()
                            + " rows=" + leakage.rowDuplicates());
        }
    }

    private void requireSubset(Long datasetId, Long subsetId, String label) {
        if (subsetId == null) {
            return;
        }
        if (datasetId == null) {
            throw new BizException(ErrorCode.TRAINING_DATASET_UNAVAILABLE,
                    label + " 指定了子集但未指定数据集");
        }
        CatalogClient.CatalogItem item = catalogClient.requireDatasetSubset(datasetId, subsetId);
        if (item == null) {
            throw new BizException(ErrorCode.TRAINING_DATASET_UNAVAILABLE,
                    label + " 不存在或不属于该数据集: " + subsetId);
        }
    }

    /** 数据集须存在且 ready（wire=available）。 */
    private void requireReadyDataset(Long id, String label) {
        CatalogClient.CatalogItem item = catalogClient.requireDataset(id);
        if (!"available".equalsIgnoreCase(item.status())) {
            throw new BizException(ErrorCode.TRAINING_DATASET_UNAVAILABLE,
                    label + " 未就绪（status=" + item.status() + "）");
        }
    }

    private void validateOutputName(String name) {
        if (!notBlank(name)) {
            return;
        }
        String n = name.trim();
        if (n.length() > 128 || !n.matches("^[A-Za-z0-9._-]+$")) {
            throw new BizException(ErrorCode.TRAINING_OUTPUT_INVALID,
                    "输出名仅允许 [A-Za-z0-9._-] 且 ≤128: " + n);
        }
    }

    private void validateOutputPath(String path) {
        if (!notBlank(path)) {
            return;
        }
        String p = path.trim();
        if (p.length() > 256 || p.startsWith("/") || p.contains("..")
                || !p.matches("^[A-Za-z0-9._/-]+$")) {
            throw new BizException(ErrorCode.TRAINING_OUTPUT_INVALID,
                    "输出路径须为相对子路径（禁绝对路径与 ..，仅 [A-Za-z0-9._/-]，≤256）");
        }
    }

    private static boolean notBlank(String s) {
        return s != null && !s.isBlank();
    }
}
