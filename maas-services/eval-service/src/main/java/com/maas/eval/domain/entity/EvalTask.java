/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.eval.domain.entity;

import com.maas.eval.domain.vo.EvalStatus;
import com.maas.eval.domain.vo.EvalType;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

/**
 * 评测任务聚合根。
 *
 * <p>分层：domain。承载评测状态流转与门禁结果。</p>
 */
public class EvalTask {

    private Long id;
    private String name;
    private Long artifactId;
    private Long inferenceInstanceId;
    private Long evalSetId;
    private EvalType evalType;
    private String metricsConfigJson;
    private String metricsResultJson;
    private BigDecimal score;
    private Boolean gatePassed;
    private String resultUri;
    private String engineJobId;
    private EvalStatus status;
    private String errorMessage;
    private OffsetDateTime startedAt;
    private OffsetDateTime finishedAt;
    private OffsetDateTime createdAt;
    private OffsetDateTime updatedAt;

    /** 是否终态。 */
    public boolean isTerminal() {
        return status.isTerminal();
    }

    /** 进入执行中。 */
    public void markRunning() {
        this.status = EvalStatus.RUNNING;
        this.startedAt = OffsetDateTime.now();
    }

    /**
     * 写入中间评测进度（保持 running）。
     *
     * @param score       当前命中率
     * @param metricsJson 部分指标 JSON
     */
    public void markProgress(BigDecimal score, String metricsJson) {
        this.score = score;
        this.metricsResultJson = metricsJson;
    }

    /**
     * 标记成功并回写分数与门禁。
     *
     * @param score       总分
     * @param gatePassed  是否通过门禁
     * @param metricsJson 明细 JSON
     */
    public void markSucceeded(BigDecimal score, boolean gatePassed, String metricsJson) {
        this.status = EvalStatus.SUCCEEDED;
        this.score = score;
        this.gatePassed = gatePassed;
        this.metricsResultJson = metricsJson;
        this.finishedAt = OffsetDateTime.now();
    }

    /**
     * 标记失败。
     *
     * @param errorMessage 原因
     */
    public void markFailed(String errorMessage) {
        this.status = EvalStatus.FAILED;
        this.errorMessage = errorMessage;
        this.finishedAt = OffsetDateTime.now();
    }

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public Long getArtifactId() {
        return artifactId;
    }

    public void setArtifactId(Long artifactId) {
        this.artifactId = artifactId;
    }

    public Long getInferenceInstanceId() {
        return inferenceInstanceId;
    }

    public void setInferenceInstanceId(Long inferenceInstanceId) {
        this.inferenceInstanceId = inferenceInstanceId;
    }

    public Long getEvalSetId() {
        return evalSetId;
    }

    public void setEvalSetId(Long evalSetId) {
        this.evalSetId = evalSetId;
    }

    public EvalType getEvalType() {
        return evalType;
    }

    public void setEvalType(EvalType evalType) {
        this.evalType = evalType;
    }

    public String getMetricsConfigJson() {
        return metricsConfigJson;
    }

    public void setMetricsConfigJson(String metricsConfigJson) {
        this.metricsConfigJson = metricsConfigJson;
    }

    public String getMetricsResultJson() {
        return metricsResultJson;
    }

    public void setMetricsResultJson(String metricsResultJson) {
        this.metricsResultJson = metricsResultJson;
    }

    public BigDecimal getScore() {
        return score;
    }

    public void setScore(BigDecimal score) {
        this.score = score;
    }

    public Boolean getGatePassed() {
        return gatePassed;
    }

    public void setGatePassed(Boolean gatePassed) {
        this.gatePassed = gatePassed;
    }

    public String getResultUri() {
        return resultUri;
    }

    public void setResultUri(String resultUri) {
        this.resultUri = resultUri;
    }

    public String getEngineJobId() {
        return engineJobId;
    }

    public void setEngineJobId(String engineJobId) {
        this.engineJobId = engineJobId;
    }

    public EvalStatus getStatus() {
        return status;
    }

    public void setStatus(EvalStatus status) {
        this.status = status;
    }

    public String getErrorMessage() {
        return errorMessage;
    }

    public void setErrorMessage(String errorMessage) {
        this.errorMessage = errorMessage;
    }

    public OffsetDateTime getStartedAt() {
        return startedAt;
    }

    public void setStartedAt(OffsetDateTime startedAt) {
        this.startedAt = startedAt;
    }

    public OffsetDateTime getFinishedAt() {
        return finishedAt;
    }

    public void setFinishedAt(OffsetDateTime finishedAt) {
        this.finishedAt = finishedAt;
    }

    public OffsetDateTime getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(OffsetDateTime createdAt) {
        this.createdAt = createdAt;
    }

    public OffsetDateTime getUpdatedAt() {
        return updatedAt;
    }

    public void setUpdatedAt(OffsetDateTime updatedAt) {
        this.updatedAt = updatedAt;
    }
}
