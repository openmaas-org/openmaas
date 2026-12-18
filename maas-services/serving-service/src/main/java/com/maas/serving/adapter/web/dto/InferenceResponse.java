/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.serving.adapter.web.dto;

import io.swagger.v3.oas.annotations.media.Schema;

import java.time.OffsetDateTime;

/**
 * 推理实例响应。
 *
 * <p>分层：adapter/web。</p>
 */
@Schema(description = "推理实例详情")
public record InferenceResponse(
        @Schema(description = "实例 ID") Long id,
        @Schema(description = "租户 ID") Long tenantId,
        @Schema(description = "实例名") String name,
        @Schema(description = "制品 ID") Long artifactId,
        @Schema(description = "基模 ID") Long baseModelId,
        @Schema(description = "引擎/后端") String engine,
        @Schema(description = "推理精度") String precision,
        @Schema(description = "设备") String device,
        @Schema(description = "最大并发 LoRA 数") Integer maxLoras,
        @Schema(description = "最大 LoRA rank") Integer maxLoraRank,
        @Schema(description = "LoRA 名称") String loraName,
        @Schema(description = "部署方式") String deploymentType,
        @Schema(description = "推理内部地址（worker/serving 调用）") String endpointUrl,
        @Schema(description = "浏览器/外部可用的 OpenAI 兼容入口基础地址（/v1）") String publicEndpointUrl,
        @Schema(description = "API Key 前缀（不返回明文）") String apiKeyPrefix,
        @Schema(description = "API Key 创建时间") OffsetDateTime apiKeyCreatedAt,
        @Schema(description = "API Key 撤销时间") OffsetDateTime apiKeyRevokedAt,
        @Schema(description = "鉴权模式：api_key/none") String authMode,
        @Schema(description = "临时免密到期时间") OffsetDateTime authDisabledUntil,
        @Schema(description = "一次性返回的 API Key 明文（仅创建/轮换）") String apiKeyOnce,
        @Schema(description = "是否 OpenAI 兼容") Boolean openaiCompatible,
        @Schema(description = "副本数") Integer replicas,
        @Schema(description = "GPU 型号") String gpuType,
        @Schema(description = "GPU 卡数") Integer gpuCount,
        @Schema(description = "实际执行节点") String nodeName,
        @Schema(description = "推理参数 JSON") String configJson,
        @Schema(description = "健康状态") String healthStatus,
        @Schema(description = "最近健康检查时间") OffsetDateTime lastHealthAt,
        @Schema(description = "状态") String status,
        @Schema(description = "失败原因") String errorMessage,
        @Schema(description = "启动时间") OffsetDateTime startedAt,
        @Schema(description = "停止时间") OffsetDateTime stoppedAt,
        @Schema(description = "创建时间") OffsetDateTime createdAt,
        @Schema(description = "更新时间") OffsetDateTime updatedAt) {
}
