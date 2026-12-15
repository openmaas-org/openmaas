/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.serving.domain.vo;

import java.time.OffsetDateTime;

/**
 * 推理端点版本历史。
 *
 * <p>分层：domain。记录一次版本切换（创建、回滚、LoRA 加载/卸载）。</p>
 *
 * @param id          版本记录 ID
 * @param tenantId    租户 ID
 * @param endpointId  端点 ID
 * @param artifactId  制品 ID，可空=仅基模
 * @param baseModelId 基模 ID
 * @param engine      推理引擎
 * @param loraName    LoRA 名称，可空
 * @param action      动作：create/rollback/load_lora/unload_lora
 * @param operator    操作人
 * @param createdAt   创建时间
 */
public record InferenceEndpointVersion(
        Long id,
        Long tenantId,
        Long endpointId,
        Long artifactId,
        Long baseModelId,
        String engine,
        String loraName,
        String action,
        String operator,
        OffsetDateTime createdAt) {
}
