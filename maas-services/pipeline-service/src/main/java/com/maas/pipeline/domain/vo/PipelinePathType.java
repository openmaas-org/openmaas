/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.pipeline.domain.vo;

import java.util.List;

/**
 * 流水线路径类型。
 *
 * <p>分层：domain。P0 固定 4 条路径，不做任意 DAG。</p>
 */
public enum PipelinePathType {

    /** 训练并部署。 */
    TRAIN_DEPLOY("TRAIN_DEPLOY", List.of(
            PipelineStageKey.BASE_MODEL, PipelineStageKey.DATASET,
            PipelineStageKey.TRAINING, PipelineStageKey.ARTIFACT,
            PipelineStageKey.INFERENCE)),

    /** 只训练，产出制品。 */
    TRAIN_ONLY("TRAIN_ONLY", List.of(
            PipelineStageKey.BASE_MODEL, PipelineStageKey.DATASET,
            PipelineStageKey.TRAINING, PipelineStageKey.ARTIFACT)),

    /** 部署已有制品。 */
    DEPLOY_ARTIFACT("DEPLOY_ARTIFACT", List.of(
            PipelineStageKey.ARTIFACT, PipelineStageKey.INFERENCE)),

    /** 直接部署基座。 */
    DEPLOY_BASE("DEPLOY_BASE", List.of(
            PipelineStageKey.BASE_MODEL, PipelineStageKey.INFERENCE)),

    /** 部署制品并评测。 */
    EVAL_ARTIFACT("EVAL_ARTIFACT", List.of(
            PipelineStageKey.ARTIFACT, PipelineStageKey.INFERENCE, PipelineStageKey.EVALUATION));

    private final String wire;
    private final List<PipelineStageKey> stages;

    PipelinePathType(String wire, List<PipelineStageKey> stages) {
        this.wire = wire;
        this.stages = stages;
    }

    /** wire 值。 */
    public String wire() {
        return wire;
    }

    /** 阶段顺序。 */
    public List<PipelineStageKey> stages() {
        return stages;
    }

    /** 由 wire 值解析。 */
    public static PipelinePathType fromWire(String value) {
        for (PipelinePathType type : values()) {
            if (type.wire.equalsIgnoreCase(value)) {
                return type;
            }
        }
        throw new IllegalArgumentException("unknown PipelinePathType: " + value);
    }
}
