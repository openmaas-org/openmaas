/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.serving.adapter.web.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;

/**
 * 模型服务目录响应（Phase 1）。
 *
 * <p>分层：adapter/web。字段与 `docs/protocol/model-service/model-service.schema.json` 对齐；
 * 当前由推理端点与图片生成队列聚合，后续可切换独立 model_service 存储。</p>
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record ModelServiceResponse(
        String serviceId,
        String revisionId,
        String revisionLabel,
        String name,
        String displayName,
        String description,
        String capability,
        List<String> inputModalities,
        List<String> outputModalities,
        @JsonProperty("interface") String interfaceType,
        List<String> executionModes,
        String status,
        String maturity,
        Health health,
        Capacity capacity,
        List<Control> controls,
        Constraints constraints,
        History history,
        Artifacts artifacts,
        Governance governance,
        Ui ui,
        List<String> tags,
        Metadata metadata) {

    /** 健康状态。 */
    public record Health(String status, String checkedAt, String message) {
    }

    /** 容量快照。 */
    public record Capacity(Integer queueDepth, Integer activeJobs, Integer concurrency,
                           Integer estimatedWaitMs) {
    }

    /** 参数控制。 */
    public record Control(String key, String label, String type, String control,
                          @JsonProperty("default") Object defaultValue,
                          Double min, Double max, Double step, String unit,
                          String group, Integer order, Boolean advanced, Boolean locked,
                          List<Option> options) {
    }

    /** 枚举选项。 */
    public record Option(Object value, String label) {
    }

    /** 服务约束。 */
    public record Constraints(Integer maxInputTokens, Integer maxOutputTokens, Integer maxImages) {
    }

    /** 历史策略。 */
    public record History(String kind, boolean contextSupported) {
    }

    /** 产物策略。 */
    public record Artifacts(boolean supported, List<String> kinds) {
    }

    /** 治理策略。 */
    public record Governance(String visibility, List<String> quotaDimensions, Retention retention,
                             Share share, Audit audit) {
    }

    /** 保留期。 */
    public record Retention(int historyDays, int artifactDays) {
    }

    /** 分享策略。 */
    public record Share(boolean allowed, boolean requiresAuth, int ttlSeconds) {
    }

    /** 审计策略。 */
    public record Audit(boolean enabled) {
    }

    /** 客户端壳。 */
    public record Ui(String clientShell, String icon, int order) {
    }

    /** 服务来源与容量元数据。 */
    public record Metadata(String source, String endpointId, String engine, String baseModelId,
                           String baseModelName, Integer contextLength, Integer maxOutputTokens,
                           Boolean requiresApiKey, Integer workerCount, Integer maxResolution,
                           ImageGenQueueStatusResponse queue, String speechMode,
                           String speechLanguage, String speechGroup, Integer speechOrder,
                           Boolean speechCommercialUse) {
    }
}
