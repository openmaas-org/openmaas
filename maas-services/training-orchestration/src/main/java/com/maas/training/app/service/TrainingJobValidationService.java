/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.training.app.service;

import com.maas.common.core.error.ErrorCode;
import com.maas.common.core.exception.BizException;
import com.maas.training.adapter.web.dto.TrainingJobCreateRequest;
import com.maas.training.adapter.web.dto.TrainingValidationIssue;
import com.maas.training.app.support.RecipeHyperparamValidator;
import com.maas.training.domain.port.CatalogClient;
import com.maas.training.infrastructure.rpc.NodeJobClient;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;

/**
 * 训练配置只读校验：逐项执行护栏并收集结果（不落库、无副作用）。
 *
 * <p>分层：app。与创建期护栏一致（变体可调度/数据集就绪/子集归属/输出合法/超参 schema）。</p>
 */
@Service
public class TrainingJobValidationService {

    private final CatalogClient catalogClient;
    private final RecipeHyperparamValidator hyperparamValidator;
    private final NodeJobClient nodeJobClient;
    @org.springframework.beans.factory.annotation.Value("${maas.training.leakage.block:false}")
    private boolean leakageBlock;

    public TrainingJobValidationService(CatalogClient catalogClient,
                                        RecipeHyperparamValidator hyperparamValidator,
                                        NodeJobClient nodeJobClient) {
        this.catalogClient = catalogClient;
        this.hyperparamValidator = hyperparamValidator;
        this.nodeJobClient = nodeJobClient;
    }

    /** 校验并返回逐项结果。 */
    public List<TrainingValidationIssue> validate(TrainingJobCreateRequest req) {
        List<TrainingValidationIssue> out = new ArrayList<>();
        run(out, "base_model", () -> catalogClient.requireBaseModel(req.baseModelId()));
        run(out, "dataset", () -> {
            CatalogClient.CatalogItem d = catalogClient.requireDataset(req.datasetId());
            if (!"available".equalsIgnoreCase(d.status())) {
                throw new BizException(ErrorCode.TRAINING_DATASET_UNAVAILABLE, "数据集未就绪: " + d.status());
            }
        });
        if (req.validationDatasetId() != null) {
            run(out, "validation_dataset", () -> {
                CatalogClient.CatalogItem d = catalogClient.requireDataset(req.validationDatasetId());
                if (!"available".equalsIgnoreCase(d.status())) {
                    throw new BizException(ErrorCode.TRAINING_DATASET_UNAVAILABLE, "验证集未就绪: " + d.status());
                }
            });
        }
        if (req.testDatasetId() != null) {
            run(out, "test_dataset", () -> {
                CatalogClient.CatalogItem d = catalogClient.requireDataset(req.testDatasetId());
                if (!"available".equalsIgnoreCase(d.status())) {
                    throw new BizException(ErrorCode.TRAINING_DATASET_UNAVAILABLE, "测试集未就绪: " + d.status());
                }
            });
        }
        boolean hasSplit = (req.trainSplit() != null && !req.trainSplit().isBlank())
                || (req.validationSplit() != null && !req.validationSplit().isBlank())
                || (req.testSplit() != null && !req.testSplit().isBlank());
        if (hasSplit) {
            run(out, "training_split", () -> {
                if (req.trainSplit() == null || req.trainSplit().isBlank()) {
                    throw new BizException(ErrorCode.INVALID_PARAM, "使用 split 时必须指定 trainSplit");
                }
                if (req.trainSubsetId() != null || req.validationSubsetId() != null || req.testSubsetId() != null
                        || req.validationDatasetId() != null || req.testDatasetId() != null) {
                    throw new BizException(ErrorCode.INVALID_PARAM,
                            "训练版本 split 不能与 subset/独立验证测试集同时使用");
                }
                catalogClient.requireTrainingSplit(req.datasetId(), req.trainSplit());
                if (req.validationSplit() != null) {
                    catalogClient.requireTrainingSplit(req.datasetId(), req.validationSplit());
                }
                if (req.testSplit() != null) {
                    catalogClient.requireTrainingSplit(req.datasetId(), req.testSplit());
                }
            });
            runLeakage(out, req.datasetId());
        } else {
            if (req.trainSubsetId() != null) {
                run(out, "train_subset", () -> requireSubset(req.datasetId(), req.trainSubsetId()));
            }
            if (req.validationSubsetId() != null) {
                run(out, "validation_subset", () -> requireSubset(req.validationDatasetId(), req.validationSubsetId()));
            }
            if (req.testSubsetId() != null) {
                run(out, "test_subset", () -> requireSubset(req.testDatasetId(), req.testSubsetId()));
            }
        }
        if (req.baseModelVariant() != null && !req.baseModelVariant().isBlank()) {
            run(out, "variant", () -> {
                CatalogClient.CatalogItem v = catalogClient.requireVariant(req.baseModelId(), req.baseModelVariant());
                if (v == null) {
                    throw new BizException(ErrorCode.TRAINING_VARIANT_UNSCHEDULABLE, "变体不存在: " + req.baseModelVariant());
                }
            });
        }
        if (req.hyperparams() != null && !req.hyperparams().isEmpty()) {
            run(out, "hyperparams", () -> hyperparamValidator.validate(req.trainerId(), req.method(), req.hyperparams()));
        }
        if (req.outputName() != null) {
            run(out, "output_name", () -> {
                String n = req.outputName().trim();
                if (n.length() > 128 || !n.matches("^[A-Za-z0-9._-]+$")) {
                    throw new BizException(ErrorCode.TRAINING_OUTPUT_INVALID, "输出名非法（仅 [A-Za-z0-9._-] 且 ≤128）: " + n);
                }
            });
        }
        if (req.outputPath() != null && !req.outputPath().isBlank()) {
            run(out, "output_path", () -> {
                String p = req.outputPath().trim();
                if (p.length() > 256 || p.startsWith("/") || p.contains("..")
                        || !p.matches("^[A-Za-z0-9._/-]+$")) {
                    throw new BizException(ErrorCode.TRAINING_OUTPUT_INVALID, "输出路径须为相对子路径: " + p);
                }
            });
        }
        // 在线节点（提示级；容器化下发需要）
        try {
            int n = nodeJobClient.candidates(1).size();
            out.add(new TrainingValidationIssue("online_node", n > 0 ? "ok" : "warn", null,
                    n > 0 ? "存在在线计算节点" : "当前无在线计算节点（容器化下发可能失败）"));
        } catch (Exception ex) {  // noqa: BLE001
            out.add(new TrainingValidationIssue("online_node", "warn", null, "节点查询失败: " + ex.getMessage()));
        }
        return out;
    }

    /** 泄漏提示/阻断。 */
    private void runLeakage(List<TrainingValidationIssue> out, Long datasetId) {
        try {
            CatalogClient.TrainingLeakage leak = catalogClient.requireTrainingLeakage(datasetId);
            boolean bad = leak.fileDuplicates() > 0 || leak.rowDuplicates() > 0;
            String level = bad ? (leakageBlock ? "error" : "warn") : "ok";
            String msg = bad
                    ? "跨 split 泄漏: files=" + leak.fileDuplicates() + " rows=" + leak.rowDuplicates()
                    : "无跨 split 泄漏";
            out.add(new TrainingValidationIssue("training_leakage", level,
                    bad ? ErrorCode.INVALID_PARAM.code() : null, msg));
        } catch (BizException ex) {
            out.add(new TrainingValidationIssue("training_leakage", "error",
                    ex.getErrorCode().code(), ex.getMessage()));
        } catch (Exception ex) {  // noqa: BLE001
            out.add(new TrainingValidationIssue("training_leakage", "error",
                    ErrorCode.INTERNAL_ERROR.code(), ex.getMessage()));
        }
    }

    private void requireSubset(Long datasetId, Long subsetId) {
        if (datasetId == null) {
            throw new BizException(ErrorCode.TRAINING_DATASET_UNAVAILABLE, "指定子集但未指定数据集");
        }
        if (catalogClient.requireDatasetSubset(datasetId, subsetId) == null) {
            throw new BizException(ErrorCode.TRAINING_DATASET_UNAVAILABLE, "子集不存在或不属于该数据集: " + subsetId);
        }
    }

    private interface Check {
        void run() throws Exception;
    }

    private void run(List<TrainingValidationIssue> out, String step, Check check) {
        try {
            check.run();
            out.add(new TrainingValidationIssue(step, "ok", null, "通过"));
        } catch (BizException ex) {
            out.add(new TrainingValidationIssue(step, "error", ex.getErrorCode().code(), ex.getMessage()));
        } catch (Exception ex) {  // noqa: BLE001
            out.add(new TrainingValidationIssue(step, "error", ErrorCode.INTERNAL_ERROR.code(), ex.getMessage()));
        }
    }
}
