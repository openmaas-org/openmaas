/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.training.app.support;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.maas.common.core.error.ErrorCode;
import com.maas.common.core.exception.BizException;
import com.maas.training.app.dto.TrainingJobCreateCmd;
import com.maas.training.domain.port.CatalogClient;
import com.maas.training.domain.vo.TrainingMethod;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** 向导字段护栏（ADR-0014 / P1）。 */
class TrainingWizardGuardTest {

    private boolean leakage = false;

    private final CatalogClient catalog = new CatalogClient() {
        @Override
        public CatalogItem requireBaseModel(Long id) {
            return new CatalogItem("base_model", id, "qwen", "available", "s3://b/m/");
        }

        @Override
        public CatalogItem requireDataset(Long id) {
            if (id == 8888L) {
                return new CatalogItem("dataset", id, "ds", "created", null);
            }
            return new CatalogItem("dataset", id, "ds", "available", "s3://b/d/");
        }

        @Override
        public CatalogItem requireDatasetSubset(Long datasetId, Long subsetId) {
            return subsetId == null ? null
                    : new CatalogItem("subset", subsetId, "train", "materialized", "s3://b/d/sub/");
        }

        @Override
        public TrainingSplit requireTrainingSplit(Long trainingVersionId, String split) {
            return new TrainingSplit("s3://b/d/" + split + "/", 1L, "c");
        }

        @Override
        public TrainingLeakage requireTrainingLeakage(Long trainingVersionId) {
            return new TrainingLeakage(leakage ? 1 : 0, leakage ? 2 : 0);
        }

        @Override
        public CatalogItem requireVariant(Long baseModelId, String variant) {
            return "missing".equals(variant) ? null
                    : new CatalogItem("variant", baseModelId, variant, "ready", "s3://b/m/" + variant + "/");
        }
    };

    private TrainingWizardGuard guard(boolean enabled) {
        return guard(enabled, false);
    }

    private TrainingWizardGuard guard(boolean enabled, boolean leakageBlock) {
        RecipeHyperparamValidator hv = new RecipeHyperparamValidator(() -> List.of(),
                new ObjectMapper(), true);
        return new TrainingWizardGuard(catalog, hv, enabled, leakageBlock);
    }

    private TrainingJobCreateCmd cmd(String variant, Long valDs, Long testDs, String outName, String outPath) {
        return cmd(variant, valDs, testDs, outName, outPath, null);
    }

    private TrainingJobCreateCmd cmd(String variant, Long valDs, Long testDs, String outName,
                                     String outPath, String trainSplit) {
        return new TrainingJobCreateCmd("t", 1L, 2L, TrainingMethod.fromWire("lora"),
                Map.of(), 5, null, null, null, null, 1, null, 1, null, null, true, null, null,
                "desc", List.of("a"), variant, valDs, testDs, null, null, null, outName, outPath,
                trainSplit, null, null);
    }

    @Test
    void acceptsValidFields() {
        assertThatCode(() -> guard(true).validateCreate(cmd("default", 2L, 2L, "my-run", "proj/run")))
                .doesNotThrowAnyException();
    }

    @Test
    void rejectsLeakageWhenBlockEnabled() {
        leakage = true;
        assertBiz(() -> guard(true, true).validateCreate(cmd(null, null, null, null, null, "train")),
                ErrorCode.INVALID_PARAM);
    }

    @Test
    void rejectsUnreadyValidationDataset() {
        assertBiz(() -> guard(true).validateCreate(cmd(null, 8888L, null, null, null)),
                ErrorCode.TRAINING_DATASET_UNAVAILABLE);
    }

    @Test
    void rejectsMissingVariant() {
        assertBiz(() -> guard(true).validateCreate(cmd("missing", null, null, null, null)),
                ErrorCode.TRAINING_VARIANT_UNSCHEDULABLE);
    }

    @Test
    void rejectsBadOutputPath() {
        assertBiz(() -> guard(true).validateCreate(cmd(null, null, null, null, "../etc")),
                ErrorCode.TRAINING_OUTPUT_INVALID);
        assertBiz(() -> guard(true).validateCreate(cmd(null, null, null, null, "/abs")),
                ErrorCode.TRAINING_OUTPUT_INVALID);
    }

    @Test
    void rejectsBadOutputName() {
        assertBiz(() -> guard(true).validateCreate(cmd(null, null, null, "bad name!", null)),
                ErrorCode.TRAINING_OUTPUT_INVALID);
    }

    @Test
    void looseModeSkipsNewValidation() {
        assertThatCode(() -> guard(false).validateCreate(cmd("missing", 8888L, null, "bad name!", "../x")))
                .doesNotThrowAnyException();
    }

    @Test
    void defaultOutputNameIsSlugSafe() {
        assertThat(guard(true).defaultOutputName("openai/clip-vit", 1L)).startsWith("clip-vit-finetune-");
    }

    private void assertBiz(Runnable r, ErrorCode expected) {
        assertThatThrownBy(r::run)
                .isInstanceOf(BizException.class)
                .extracting(e -> ((BizException) e).getErrorCode())
                .isEqualTo(expected);
    }
}
